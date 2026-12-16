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
}
