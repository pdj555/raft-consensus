package io.distributed.consensus.raft.core;

import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.Callable;
import java.util.concurrent.Delayed;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * The node's single-threaded event loop, run on simulated time. Tasks execute in the order the simulation dequeues
 * them, so a run is a pure function of its seed. A killed scheduler drops every task it still holds: that is a crash.
 */
final class SimScheduler extends AbstractExecutorService implements ScheduledExecutorService {

    private final Simulation sim;
    private boolean shutdown;
    private boolean dead;

    SimScheduler(final Simulation sim) {
        this.sim = sim;
    }

    boolean dead() {
        return dead;
    }

    void kill() {
        shutdown = true;
        dead = true;
    }

    @Override
    public void execute(final Runnable task) {
        if (shutdown) {
            throw new RejectedExecutionException("scheduler is shut down");
        }
        sim.schedule(0, this, task);
    }

    @Override
    public ScheduledFuture<?> scheduleAtFixedRate(final Runnable task, final long initialDelay, final long period,
                                                  final TimeUnit unit) {
        if (shutdown) {
            throw new RejectedExecutionException("scheduler is shut down");
        }
        final Periodic periodic = new Periodic(task, Math.max(1, unit.toMillis(period)));
        sim.schedule(unit.toMillis(initialDelay), this, periodic);
        return periodic;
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
        shutdown = true;
    }

    @Override
    public List<Runnable> shutdownNow() {
        kill();
        return List.of();
    }

    @Override
    public boolean isShutdown() {
        return shutdown;
    }

    @Override
    public boolean isTerminated() {
        return shutdown;
    }

    @Override
    public boolean awaitTermination(final long timeout, final TimeUnit unit) {
        return true;
    }

    private final class Periodic implements ScheduledFuture<Object>, Runnable {

        private final Runnable task;
        private final long periodMillis;
        private boolean cancelled;

        Periodic(final Runnable task, final long periodMillis) {
            this.task = task;
            this.periodMillis = periodMillis;
        }

        @Override
        public void run() {
            if (cancelled || shutdown) {
                return;
            }
            task.run();
            sim.schedule(periodMillis, SimScheduler.this, this);
        }

        @Override
        public boolean cancel(final boolean mayInterruptIfRunning) {
            cancelled = true;
            return true;
        }

        @Override
        public boolean isCancelled() {
            return cancelled;
        }

        @Override
        public boolean isDone() {
            return cancelled;
        }

        @Override
        public Object get() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Object get(final long timeout, final TimeUnit unit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long getDelay(final TimeUnit unit) {
            return 0;
        }

        @Override
        public int compareTo(final Delayed other) {
            return Long.compare(getDelay(TimeUnit.NANOSECONDS), other.getDelay(TimeUnit.NANOSECONDS));
        }
    }
}
