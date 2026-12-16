package io.distributed.consensus.raft.core;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.AppenderBase;

/**
 * The node catches and logs every exception its event loop throws. Inside a simulation an error log is a failure of
 * that run, so this appender hands it to the simulation running on the current thread.
 */
public final class SimLogAppender extends AppenderBase<ILoggingEvent> {

    @Override
    protected void append(final ILoggingEvent event) {
        final Simulation sim = Simulation.current();
        final IThrowableProxy error = event.getThrowableProxy();
        final String message = event.getFormattedMessage()
                + (error == null ? "" : ": " + error.getClassName() + ": " + error.getMessage());
        if (sim != null) {
            sim.nodeError(message);
        } else {
            System.err.println(message);
        }
    }
}
