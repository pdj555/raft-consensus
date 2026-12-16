package io.distributed.consensus.raft.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.SplittableRandom;
import java.util.function.Consumer;

/**
 * A whole cluster in one thread on simulated time. A crash discards the node and everything queued on its event loop;
 * a restart builds a new node on the same {@link MemoryStorage}, which plays the part of its disk.
 *
 * <p>The seed fixes everything: network delays, drops, duplicates,
 * partitions, crashes, restarts, client traffic and every node's election timeouts. The same seed always replays the
 * same run, event for event.
 *
 * <p>A run has two phases. During chaos the network drops, duplicates and reorders messages while nodes crash,
 * restart and get partitioned. Then the faults stop: every node comes back, the network heals, and a leader must be
 * elected and a proposal applied on every node within {@link #LIVENESS_MILLIS}. {@link Invariants} checks the Raft
 * safety properties after every event of both phases.
 */
final class Simulation {

    static final long CHAOS_MILLIS = 10_000;
    static final long LIVENESS_MILLIS = 5_000;

    private static final ThreadLocal<Simulation> CURRENT = new ThreadLocal<>();

    /** Outcome of one seed. {@code violation} is {@code null} when every check held. */
    record Result(long seed, int size, String violation, long atMillis, long events, long checks, int committed,
                  int leaders) {

        boolean failed() {
            return violation != null;
        }

        String replay() {
            return "mvn -q -pl raft-core test -Dtest=SimulationTest#replay -Dsim.seed=" + seed + " -Dsim.size="
                    + size;
        }
    }

    private record Event(long time, long seq, SimScheduler owner, Runnable task) {
    }

    private final long seed;
    private final int size;
    private final SplittableRandom random;
    private final PriorityQueue<Event> queue = new PriorityQueue<>(
            Comparator.comparingLong(Event::time).thenComparingLong(Event::seq));
    private final NodeId[] ids;
    private final Map<NodeId, Integer> index = new HashMap<>();
    private final DefaultRaftNode[] nodes;
    private final SimScheduler[] schedulers;
    private final MemoryStorage[] disks;
    private final int[] side;
    private final Invariants invariants;
    private final Consumer<String> trace;
    private final Recording recording;

    private final double drop;
    private final double duplicate;
    private final long minDelay;
    private final long maxDelay;
    private boolean faults = true;

    private long now;
    private long seq;
    private long events;
    private int proposals;
    private String probeAcked;

    Simulation(final long seed, final int size, final Consumer<String> trace) {
        this(seed, size, trace, null);
    }

    Simulation(final long seed, final int size, final Consumer<String> trace, final Recording recording) {
        this.seed = seed;
        this.recording = recording;
        this.size = size;
        this.random = new SplittableRandom(seed);
        this.trace = trace;
        this.ids = new NodeId[size];
        this.nodes = new DefaultRaftNode[size];
        this.schedulers = new SimScheduler[size];
        this.disks = new MemoryStorage[size];
        this.side = new int[size];
        for (int i = 0; i < size; i++) {
            ids[i] = new NodeId("n" + i);
            disks[i] = new MemoryStorage();
            index.put(ids[i], i);
        }
        this.drop = random.nextDouble() * 0.2;
        this.duplicate = random.nextDouble() * 0.1;
        this.minDelay = 1 + random.nextLong(5);
        this.maxDelay = minDelay + random.nextLong(60);
        this.invariants = new Invariants(this, size);
    }

    static Simulation current() {
        return CURRENT.get();
    }

    static Result run(final long seed, final int size) {
        return new Simulation(seed, size, null).run();
    }

    Result run() {
        CURRENT.set(this);
        try {
            log("seed %d, %d nodes, drop %.3f, duplicate %.3f, delay %d..%d ms", seed, size, drop, duplicate,
                    minDelay, maxDelay);
            for (int i = 0; i < size; i++) {
                start(i);
            }
            schedule(random.nextLong(100, 700), null, this::fault);
            schedule(random.nextLong(20, 80), null, this::propose);
            runUntil(CHAOS_MILLIS);
            if (!invariants.failed()) {
                settle();
            }
            return new Result(seed, size, invariants.violation(), invariants.failedAt(), events, invariants.checks(),
                    invariants.committed(), invariants.leaders());
        } finally {
            CURRENT.remove();
        }
    }

    long now() {
        return now;
    }

    DefaultRaftNode node(final int i) {
        return nodes[i];
    }

    void schedule(final long delay, final SimScheduler owner, final Runnable task) {
        queue.add(new Event(now + delay, seq++, owner, task));
    }

    void nodeError(final String message) {
        invariants.fail("node threw: " + message);
    }

    /** A fault, election or milestone: goes to the trace and to the recording. */
    void note(final String text) {
        log("%s", text);
        if (recording != null) {
            recording.event(now, text);
        }
    }

    /** Cluster state for one recording frame; see {@link Recording}. */
    long[] frame(final long time) {
        final long[] frame = new long[4 + 4 * size];
        frame[0] = time;
        frame[1] = invariants.checks();
        frame[2] = invariants.committed();
        for (int i = 0; i < size; i++) {
            frame[3] |= (long) side[i] << i;
            final DefaultRaftNode node = nodes[i];
            if (node != null) {
                frame[4 + 4 * i] = node.role().ordinal() + 1;
                frame[5 + 4 * i] = node.currentTerm();
                frame[6 + 4 * i] = node.log().lastIndex();
                frame[7 + 4 * i] = node.commitIndex();
            }
        }
        return frame;
    }

    void log(final String format, final Object... args) {
        if (trace != null) {
            trace.accept(String.format("%6d  ", now) + String.format(format, args));
        }
    }

    private void runUntil(final long time) {
        while (!invariants.failed() && !queue.isEmpty() && queue.peek().time() <= time) {
            final Event event = queue.poll();
            if (recording != null) {
                recording.sampleBefore(event.time(), this);
            }
            now = event.time();
            if (event.owner() != null && event.owner().dead()) {
                continue;
            }
            events++;
            event.task().run();
            invariants.afterEvent();
        }
        now = Math.max(now, time);
        if (recording != null) {
            recording.sampleBefore(now + 1, this);
        }
    }

    /**
     * Faults stop and every node returns. Within the bound a leader must commit a fresh proposal and every node must
     * apply every command a client was told had committed.
     */
    private void settle() {
        faults = false;
        heal();
        for (int i = 0; i < size; i++) {
            if (nodes[i] == null) {
                restart(i);
            }
        }
        note("faults stop, every node back, network healed");
        final long deadline = now + LIVENESS_MILLIS;
        while (now < deadline && !invariants.failed()) {
            runUntil(now + 50);
            if (probeAcked != null && invariants.acknowledgedEverywhere()) {
                note("every acknowledged command applied on every node");
                return;
            }
            if (probeAcked == null) {
                final int leader = newestLeader();
                if (leader >= 0) {
                    submit(leader, "p" + (++proposals), true);
                }
            }
        }
        invariants.checkAcknowledged();
        if (!invariants.failed()) {
            final int leader = newestLeader();
            invariants.fail(leader < 0
                    ? "liveness: no leader " + LIVENESS_MILLIS + " ms after faults stopped"
                    : "liveness: no proposal applied on every node " + LIVENESS_MILLIS + " ms after faults stopped");
        }
    }

    private int newestLeader() {
        int best = -1;
        for (int i = 0; i < size; i++) {
            if (nodes[i] != null && nodes[i].role() == DefaultRaftNode.Role.LEADER
                    && (best < 0 || nodes[i].currentTerm() > nodes[best].currentTerm())) {
                best = i;
            }
        }
        return best;
    }

    private void fault() {
        if (!faults) {
            return;
        }
        final double roll = random.nextDouble();
        final int target = random.nextInt(size);
        if (roll < 0.3 && nodes[target] != null) {
            crash(target);
        } else if (roll < 0.6 && nodes[target] == null) {
            restart(target);
        } else if (roll < 0.8) {
            partition();
        } else {
            heal();
        }
        schedule(random.nextLong(100, 700), null, this::fault);
    }

    private void propose() {
        if (!faults) {
            return;
        }
        final List<Integer> leaders = new ArrayList<>();
        final List<Integer> up = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            if (nodes[i] != null) {
                up.add(i);
                if (nodes[i].role() == DefaultRaftNode.Role.LEADER) {
                    leaders.add(i);
                }
            }
        }
        final List<Integer> pool = !leaders.isEmpty() && random.nextDouble() < 0.9 ? leaders : up;
        if (!pool.isEmpty()) {
            submit(pool.get(random.nextInt(pool.size())), "c" + (++proposals), false);
        }
        schedule(random.nextLong(20, 80), null, this::propose);
    }

    private void submit(final int i, final String command, final boolean probe) {
        log("client -> n%d: %s", i, command);
        nodes[i].apply(command.getBytes(StandardCharsets.UTF_8)).thenAccept(response -> {
            if (response.status() == ClientResponse.Status.SUCCESS) {
                log("n%d acknowledged %s", i, command);
                invariants.acknowledged(command);
                if (probe && probeAcked == null) {
                    probeAcked = command;
                }
            }
        });
    }

    private void start(final int i) {
        final RaftConfig.Builder config = RaftConfig.builder().localNodeId(ids[i]);
        for (final NodeId id : ids) {
            config.addClusterMember(id);
        }
        schedulers[i] = new SimScheduler(this);
        nodes[i] = new DefaultRaftNode(config.build(), command -> {
            invariants.applied(i, new String(command, StandardCharsets.UTF_8));
            return command;
        }, this::send, schedulers[i], disks[i], () -> now * 1_000_000L, new SplittableRandom(random.nextLong()), null);
        invariants.started(i);
        nodes[i].start();
    }

    private void crash(final int i) {
        note("n" + i + " crashed");
        schedulers[i].kill();
        nodes[i] = null;
    }

    private void restart(final int i) {
        note("n" + i + " restarted from storage");
        start(i);
    }

    private void partition() {
        final List<String> a = new ArrayList<>();
        final List<String> b = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            side[i] = random.nextInt(2);
            (side[i] == 0 ? a : b).add("n" + i);
        }
        note(a.isEmpty() || b.isEmpty() ? "partition healed"
                : "partition " + String.join(" ", a) + " | " + String.join(" ", b));
    }

    private void heal() {
        boolean split = false;
        for (final int s : side) {
            split |= s != side[0];
        }
        java.util.Arrays.fill(side, 0);
        if (split) {
            note("partition healed");
        }
    }

    private boolean connected(final int a, final int b) {
        return side[a] == side[b];
    }

    private void send(final RaftMessage message) {
        final int from = index.get(message.source());
        final int to = index.get(message.destination());
        if (!connected(from, to) || (faults && random.nextDouble() < drop)) {
            return;
        }
        deliver(message, from, to);
        if (faults && random.nextDouble() < duplicate) {
            deliver(message, from, to);
        }
    }

    private void deliver(final RaftMessage message, final int from, final int to) {
        final long sentAt = now;
        schedule(random.nextLong(minDelay, maxDelay + 1), null, () -> {
            if (nodes[to] != null && connected(from, to)) {
                if (trace != null) {
                    log("n%d -> n%d %s", from, to, describe(message));
                }
                if (recording != null) {
                    recording.message(sentAt, now, from, to, message);
                }
                nodes[to].handleMessage(message);
            }
        });
    }

    private static String describe(final RaftMessage message) {
        return switch (message) {
            case RequestVoteRequest m -> "RequestVote term " + m.term() + " last " + m.lastLogIndex() + "/"
                    + m.lastLogTerm();
            case RequestVoteResponse m -> "Vote term " + m.term() + (m.voteGranted() ? " granted" : " denied");
            case AppendEntriesRequest m -> "Append term " + m.term() + " prev " + m.prevLogIndex() + "/"
                    + m.prevLogTerm() + " entries " + m.entries().size() + " commit " + m.leaderCommit();
            case AppendEntriesResponse m -> "AppendReply term " + m.term() + (m.success() ? " ok " : " fail ")
                    + m.matchIndex();
        };
    }
}
