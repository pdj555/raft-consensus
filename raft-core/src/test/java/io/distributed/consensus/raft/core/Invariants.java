package io.distributed.consensus.raft.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The safety properties from the Raft paper (figure 3), checked against live node state after every simulation
 * event, plus the client-facing one: an acknowledged command is never lost.
 *
 * <ul>
 *   <li>Election Safety: at most one leader per term.</li>
 *   <li>Log Matching: two logs with an entry of the same index and term are identical up to that index.</li>
 *   <li>Leader Completeness: a new leader holds every entry committed before its term.</li>
 *   <li>State Machine Safety: no two nodes apply different commands at the same position.</li>
 *   <li>Durability: every acknowledged command is applied, by every node, once faults stop.</li>
 * </ul>
 *
 * Every command in a run is unique, so the sequence of applied commands stands in for the committed log.
 */
final class Invariants {

    private final Simulation sim;
    private final int size;
    private final Map<Long, Integer> leaders = new HashMap<>();
    private final List<String> committed = new ArrayList<>();
    private final Map<String, Integer> position = new HashMap<>();
    private final List<String> acknowledged = new ArrayList<>();
    private final int[] appliedCount;
    private final long[] leaderTermChecked;
    private final long[] seenLastIndex;
    private final LogEntry[] seenLastEntry;

    private String violation;
    private long failedAt = -1;
    private long checks;

    Invariants(final Simulation sim, final int size) {
        this.sim = sim;
        this.size = size;
        this.appliedCount = new int[size];
        this.leaderTermChecked = new long[size];
        this.seenLastIndex = new long[size];
        this.seenLastEntry = new LogEntry[size];
    }

    boolean failed() {
        return violation != null;
    }

    String violation() {
        return violation;
    }

    long failedAt() {
        return failedAt;
    }

    long checks() {
        return checks;
    }

    int committed() {
        return committed.size();
    }

    int leaders() {
        return leaders.size();
    }

    void fail(final String message) {
        if (violation == null) {
            violation = message;
            failedAt = sim.now();
            sim.log("VIOLATION %s", message);
        }
    }

    /** A node starts with a fresh state machine and replays the committed log from the beginning. */
    void started(final int i) {
        appliedCount[i] = 0;
        leaderTermChecked[i] = -1;
        seenLastIndex[i] = -1;
        seenLastEntry[i] = null;
    }

    void applied(final int i, final String command) {
        checks++;
        sim.log("n%d applied %s", i, command);
        final int k = appliedCount[i]++;
        if (k == committed.size()) {
            committed.add(command);
            position.put(command, k);
        } else if (!committed.get(k).equals(command)) {
            fail(String.format("State Machine Safety: n%d applied %s as command %d, another node applied %s",
                    i, command, k + 1, committed.get(k)));
        }
    }

    void acknowledged(final String command) {
        acknowledged.add(command);
    }

    boolean appliedEverywhere(final String command) {
        final Integer k = position.get(command);
        if (k == null) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            if (sim.node(i) == null || appliedCount[i] <= k) {
                return false;
            }
        }
        return true;
    }

    boolean acknowledgedEverywhere() {
        for (final String command : acknowledged) {
            if (!appliedEverywhere(command)) {
                return false;
            }
        }
        return true;
    }

    void checkAcknowledged() {
        for (final String command : acknowledged) {
            checks++;
            if (!appliedEverywhere(command)) {
                fail("Durability: acknowledged command " + command
                        + (position.containsKey(command) ? " is missing on a node" : " was never applied"));
                return;
            }
        }
    }

    void afterEvent() {
        for (int i = 0; i < size && violation == null; i++) {
            final DefaultRaftNode node = sim.node(i);
            if (node == null) {
                continue;
            }
            if (node.role() == DefaultRaftNode.Role.LEADER) {
                checkElectionSafety(i, node);
            }
            final RaftLog log = node.log();
            final long last = log.lastIndex();
            final LogEntry lastEntry = last == 0 ? null : log.entryAt(last);
            if (last != seenLastIndex[i] || lastEntry != seenLastEntry[i]) {
                seenLastIndex[i] = last;
                seenLastEntry[i] = lastEntry;
                checkLogMatching(i, log);
            }
        }
    }

    private void checkElectionSafety(final int i, final DefaultRaftNode node) {
        checks++;
        final long term = node.currentTerm();
        final Integer previous = leaders.putIfAbsent(term, i);
        if (previous != null && previous != i) {
            fail(String.format("Election Safety: n%d and n%d are both leader of term %d", previous, i, term));
            return;
        }
        if (leaderTermChecked[i] != term) {
            leaderTermChecked[i] = term;
            sim.note("n" + i + " elected leader of term " + term);
            checkLeaderCompleteness(i, node.log());
        }
    }

    private void checkLeaderCompleteness(final int i, final RaftLog log) {
        checks++;
        int k = 0;
        for (long x = 1; x <= log.lastIndex() && k < committed.size(); x++) {
            final LogEntry entry = log.entryAt(x);
            if (entry.isNoOp()) {
                continue;
            }
            final String command = new String(entry.command(), StandardCharsets.UTF_8);
            if (!command.equals(committed.get(k))) {
                fail(String.format("Leader Completeness: leader n%d has %s at index %d where committed command %d"
                        + " is %s", i, command, x, k + 1, committed.get(k)));
                return;
            }
            k++;
        }
        if (k < committed.size()) {
            fail(String.format("Leader Completeness: leader n%d is missing committed command %s", i,
                    committed.get(k)));
        }
    }

    private void checkLogMatching(final int i, final RaftLog a) {
        for (int j = 0; j < size && violation == null; j++) {
            final DefaultRaftNode other = sim.node(j);
            if (j == i || other == null) {
                continue;
            }
            checks++;
            final RaftLog b = other.log();
            long k = Math.min(a.lastIndex(), b.lastIndex());
            while (k > 0 && a.termAt(k) != b.termAt(k)) {
                k--;
            }
            final long agreed = k;
            for (long x = agreed; x > 0; x--) {
                final LogEntry left = a.entryAt(x);
                final LogEntry right = b.entryAt(x);
                if (left != right && !left.equals(right)) {
                    fail(String.format("Log Matching: n%d and n%d hold the same term at index %d but differ at"
                            + " index %d", i, j, agreed, x));
                    return;
                }
            }
        }
    }
}
