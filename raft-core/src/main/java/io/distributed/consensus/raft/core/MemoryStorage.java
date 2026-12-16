package io.distributed.consensus.raft.core;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link RaftStorage} held in memory. It outlives the node that writes to it, so a node rebuilt on the same instance
 * recovers its term, vote and log, but it does not survive the process.
 */
public final class MemoryStorage implements RaftStorage {

    private final List<LogEntry> log = new ArrayList<>();
    private long term;
    private NodeId votedFor;

    @Override
    public synchronized void saveTermAndVote(final long term, final NodeId votedFor) {
        this.term = term;
        this.votedFor = votedFor;
    }

    @Override
    public synchronized void saveLog(final long fromIndex, final List<LogEntry> entries) {
        if (fromIndex < 1 || fromIndex > log.size() + 1) {
            throw new IllegalArgumentException("fromIndex " + fromIndex + " leaves a gap after " + log.size());
        }
        log.subList((int) fromIndex - 1, log.size()).clear();
        log.addAll(entries);
    }

    @Override
    public synchronized State load() {
        return new State(term, votedFor, log);
    }
}
