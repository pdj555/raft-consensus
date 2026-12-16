package io.distributed.consensus.raft.core;

import java.util.List;

/**
 * Stable storage for the state Raft requires to survive a restart: the current term, the vote cast in it, and the
 * log. The node writes through this interface before it sends any message that depends on the write, so each call
 * must be durable when it returns.
 */
public interface RaftStorage {

    /**
     * State recovered at startup.
     *
     * @param term     last saved term
     * @param votedFor vote cast in {@code term}, or {@code null}
     * @param log      saved entries starting at index 1
     */
    record State(long term, NodeId votedFor, List<LogEntry> log) {

        /** State of a node that has never run. */
        public static final State EMPTY = new State(0, null, List.of());

        public State {
            log = List.copyOf(log);
        }
    }

    /**
     * Records the current term and the vote cast in it.
     *
     * @param term     current term
     * @param votedFor candidate voted for in {@code term}, or {@code null}
     */
    void saveTermAndVote(long term, NodeId votedFor);

    /**
     * Replaces every saved entry at {@code fromIndex} and above with {@code entries}.
     *
     * @param fromIndex index of the first entry in {@code entries}
     * @param entries   entries to store from {@code fromIndex} on
     */
    void saveLog(long fromIndex, List<LogEntry> entries);

    /**
     * Reads back everything saved so far.
     *
     * @return saved state, {@link State#EMPTY} if nothing was saved
     */
    State load();
}
