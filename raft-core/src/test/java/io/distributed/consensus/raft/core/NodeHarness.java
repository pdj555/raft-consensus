package io.distributed.consensus.raft.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Delayed;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * One node driven by hand: tasks run inline, time moves only when a test says so, and sent messages are captured.
 * For pinning down a single exchange of messages; {@link Simulation} covers whole clusters.
 */
final class NodeHarness {

    final DefaultRaftNode node;
    final List<RaftMessage> sent = new ArrayList<>();
    final List<String> applied = new ArrayList<>();
    private final Inline scheduler = new Inline();
    private long nanos;

    NodeHarness(final int self, final int size) {
        this(self, size, new MemoryStorage());
    }

    NodeHarness(final int self, final int size, final RaftStorage storage) {
        final RaftConfig.Builder config = RaftConfig.builder().localNodeId(id(self));
        for (int i = 0; i < size; i++) {
            config.addClusterMember(id(i));
        }
        node = new DefaultRaftNode(config.build(), command -> {
            applied.add(new String(command, StandardCharsets.UTF_8));
            return command;
        }, sent::add, scheduler, storage, () -> nanos, new SplittableRandom(self), null);
        node.start();
    }

    static NodeId id(final int i) {
        return new NodeId("n" + i);
    }

    /** Moves the clock forward and runs one tick. */
    void advance(final long millis) {
        nanos += millis * 1_000_000L;
        scheduler.ticker.run();
    }

    /** Lets the election timeout fire and returns the term the node campaigns in. */
    long campaign() {
        advance(1_000);
        return node.currentTerm();
    }

    void receive(final RaftMessage message) {
        node.handleMessage(message);
    }

    CompletableFuture<ClientResponse> propose(final String command) {
        return node.apply(command.getBytes(StandardCharsets.UTF_8));
    }

    <T extends RaftMessage> List<T> sent(final Class<T> type) {
        return sent.stream().filter(type::isInstance).map(type::cast).toList();
    }

    <T extends RaftMessage> T last(final Class<T> type) {
        final List<T> messages = sent(type);
        return messages.get(messages.size() - 1);
    }

    static LogEntry entry(final long index, final long term, final String command) {
        return new LogEntry(index, term, command == null ? null : command.getBytes(StandardCharsets.UTF_8));
    }

    private static final class Inline extends AbstractExecutorService implements ScheduledExecutorService {

        private Runnable ticker;

        @Override
        public void execute(final Runnable task) {
            task.run();
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(final Runnable task, final long initialDelay,
                                                      final long period, final TimeUnit unit) {
            ticker = task;
            return new ScheduledFuture<Object>() {
                @Override
                public long getDelay(final TimeUnit u) {
                    return 0;
                }

                @Override
                public int compareTo(final Delayed other) {
                    return 0;
                }

                @Override
                public boolean cancel(final boolean interrupt) {
                    return true;
                }

                @Override
                public boolean isCancelled() {
                    return false;
                }

                @Override
                public boolean isDone() {
                    return false;
                }

                @Override
                public Object get() {
                    return null;
                }

                @Override
                public Object get(final long timeout, final TimeUnit u) {
                    return null;
                }
            };
        }

        @Override
        public ScheduledFuture<?> schedule(final Runnable command, final long delay, final TimeUnit unit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <V> ScheduledFuture<V> schedule(final Callable<V> callable, final long delay, final TimeUnit unit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ScheduledFuture<?> scheduleWithFixedDelay(final Runnable command, final long initialDelay,
                                                         final long delay, final TimeUnit unit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void shutdown() {
        }

        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(final long timeout, final TimeUnit unit) {
            return true;
        }
    }
}
