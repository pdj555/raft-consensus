package io.distributed.consensus.raft.core;

import static io.distributed.consensus.raft.core.NodeHarness.id;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Regressions, one per bug the simulation found. Each names the seed that first exposed it. */
final class DefaultRaftNodeTest {

    /** Seed 1, 5 nodes: a duplicated vote made a two-node minority elect a leader. */
    @Test
    void duplicateVoteIsCountedOnce() {
        final NodeHarness h = new NodeHarness(0, 5);
        final long term = h.campaign();
        final RequestVoteResponse vote = new RequestVoteResponse(id(1), id(0), term, true);
        h.receive(vote);
        h.receive(vote);
        assertThat(h.node.role()).isEqualTo(DefaultRaftNode.Role.CANDIDATE);
        h.receive(new RequestVoteResponse(id(2), id(0), term, true));
        assertThat(h.node.role()).isEqualTo(DefaultRaftNode.Role.LEADER);
    }

    /** Seed 1, 3 nodes: term, vote and log lived only in memory, so a restart erased committed entries. */
    @Test
    void restartKeepsTermVoteAndLog() {
        final MemoryStorage disk = new MemoryStorage();
        final NodeHarness before = new NodeHarness(0, 3, disk);
        before.receive(new RequestVoteRequest(id(1), id(0), 1, 0, 0));
        before.receive(new AppendEntriesRequest(id(1), id(0), 1, 0, 0,
                java.util.List.of(NodeHarness.entry(1, 1, "x")), 0));
        assertThat(before.last(RequestVoteResponse.class).voteGranted()).isTrue();

        final NodeHarness after = new NodeHarness(0, 3, disk);
        assertThat(after.node.currentTerm()).isEqualTo(1);
        assertThat(after.node.log().lastIndex()).isEqualTo(1);
        after.receive(new RequestVoteRequest(id(2), id(0), 1, 1, 1));
        assertThat(after.last(RequestVoteResponse.class).voteGranted()).isFalse();
    }

    /** Seed 5, 3 nodes: a deposed leader told the client its command committed when another entry took its slot. */
    @Test
    void overwrittenProposalIsNotAcknowledged() {
        final NodeHarness h = new NodeHarness(0, 3);
        final long term = h.campaign();
        h.receive(new RequestVoteResponse(id(1), id(0), term, true));
        assertThat(h.node.role()).isEqualTo(DefaultRaftNode.Role.LEADER);
        final var response = h.propose("x");

        final long next = term + 1;
        h.receive(new AppendEntriesRequest(id(2), id(0), next, 1, term,
                java.util.List.of(NodeHarness.entry(2, next, "y")), 2));

        assertThat(h.applied).containsExactly("y");
        assertThat(response).isCompleted();
        assertThat(response.join().status()).isNotEqualTo(ClientResponse.Status.SUCCESS);
    }

    /**
     * Seed 477, 5 nodes: a node elected leader again reused nextIndex and matchIndex from its earlier term. Stale
     * nextIndex pointed past its log and threw; stale matchIndex counts a follower toward a majority it is not in.
     */
    @Test
    void newLeaderStartsReplicationStateFresh() {
        final NodeHarness h = new NodeHarness(0, 5);
        final long first = h.campaign();
        h.receive(new RequestVoteResponse(id(1), id(0), first, true));
        h.receive(new RequestVoteResponse(id(2), id(0), first, true));
        for (final String command : java.util.List.of("a", "b", "c", "d")) {
            h.propose(command);
        }
        h.receive(new AppendEntriesResponse(id(1), id(0), first, true, 5));
        assertThat(h.node.commitIndex()).isZero();

        final long second = first + 1;
        h.receive(new AppendEntriesRequest(id(2), id(0), second, 1, first,
                java.util.List.of(NodeHarness.entry(2, second, null)), 0));
        assertThat(h.node.log().lastIndex()).isEqualTo(2);

        final long third = h.campaign();
        h.receive(new RequestVoteResponse(id(3), id(0), third, true));
        h.receive(new RequestVoteResponse(id(4), id(0), third, true));
        assertThat(h.node.role()).isEqualTo(DefaultRaftNode.Role.LEADER);
        h.receive(new AppendEntriesResponse(id(3), id(0), third, true, 3));

        assertThat(h.node.commitIndex()).as("only n0 and n3 hold index 3").isZero();
    }

    /**
     * Suspected from code review, not found by the simulation because it costs only time: a reordered, older success
     * moved a follower's matchIndex and nextIndex backwards, so the leader resent entries the follower held.
     */
    @Test
    void staleSuccessDoesNotMoveProgressBackwards() {
        final NodeHarness h = new NodeHarness(0, 3);
        final long term = h.campaign();
        h.receive(new RequestVoteResponse(id(1), id(0), term, true));
        h.propose("a");
        h.propose("b");
        h.receive(new AppendEntriesResponse(id(1), id(0), term, true, 3));
        h.receive(new AppendEntriesResponse(id(1), id(0), term, true, 1));
        h.advance(100);

        final AppendEntriesRequest heartbeat = h.sent(AppendEntriesRequest.class).stream()
                .filter(m -> m.destination().equals(id(1))).reduce((a, b) -> b).orElseThrow();
        assertThat(heartbeat.prevLogIndex()).isEqualTo(3);
        assertThat(h.node.commitIndex()).isEqualTo(3);
    }

    /**
     * Suspected from code review. On success a follower reported its whole log as matching and committed up to its
     * own last index, though the request verified only through {@code prevLogIndex + entries}. This leader always
     * sends its entire suffix, so the extra entries were always its own and no simulation seed can reach the bug;
     * a leader that batched entries would. Here a hand-built request leaves a stale entry unverified.
     */
    @Test
    void followerVouchesOnlyForEntriesTheRequestChecked() {
        final NodeHarness h = new NodeHarness(0, 3);
        h.receive(new AppendEntriesRequest(id(1), id(0), 1, 0, 0, java.util.List.of(
                NodeHarness.entry(1, 1, "a"), NodeHarness.entry(2, 1, "stale"), NodeHarness.entry(3, 1, "stale2")),
                0));

        h.receive(new AppendEntriesRequest(id(2), id(0), 2, 1, 1, java.util.List.of(), 2));

        final AppendEntriesResponse reply = h.last(AppendEntriesResponse.class);
        assertThat(reply.success()).isTrue();
        assertThat(reply.matchIndex()).isEqualTo(1);
        assertThat(h.node.commitIndex()).isEqualTo(1);
        assertThat(h.applied).containsExactly("a");
    }

    /**
     * Code review: a failed log write left memory ahead of storage. The leader's retry then found nothing to append,
     * skipped the write, and got a success for an entry that was never saved. The node now stops instead.
     */
    @Test
    void failedLogWriteStopsTheNode() {
        final FailFirstLogWrite disk = new FailFirstLogWrite();
        final NodeHarness h = new NodeHarness(0, 3, disk);
        final AppendEntriesRequest request = new AppendEntriesRequest(id(1), id(0), 1, 0, 0,
                java.util.List.of(NodeHarness.entry(1, 1, "x")), 0);

        h.receive(request);
        h.receive(request);

        assertThat(h.sent(AppendEntriesResponse.class)).noneMatch(AppendEntriesResponse::success);
        assertThat(disk.load().log()).isEmpty();
    }

    /** Code review: a leader whose log write failed never answered the client. */
    @Test
    void failedLogWriteFailsTheProposal() {
        final NodeHarness h = new NodeHarness(0, 3, new FailFirstLogWrite());
        final long term = h.campaign();
        h.receive(new RequestVoteResponse(id(1), id(0), term, true));
        assertThat(h.node.role()).isEqualTo(DefaultRaftNode.Role.LEADER);

        final var response = h.propose("x");

        assertThat(response).isCompleted();
        assertThat(response.join().status()).isNotEqualTo(ClientResponse.Status.SUCCESS);
    }

    /** Storage whose first log write fails, as a full disk would. */
    private static final class FailFirstLogWrite implements RaftStorage {
        private final MemoryStorage disk = new MemoryStorage();
        private boolean failed;

        @Override
        public void saveTermAndVote(final long term, final NodeId votedFor) {
            disk.saveTermAndVote(term, votedFor);
        }

        @Override
        public void saveLog(final long fromIndex, final java.util.List<LogEntry> entries) {
            if (!failed) {
                failed = true;
                throw new java.io.UncheckedIOException(new java.io.IOException("disk full"));
            }
            disk.saveLog(fromIndex, entries);
        }

        @Override
        public State load() {
            return disk.load();
        }
    }
}
