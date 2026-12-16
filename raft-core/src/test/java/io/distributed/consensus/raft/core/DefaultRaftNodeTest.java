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
}
