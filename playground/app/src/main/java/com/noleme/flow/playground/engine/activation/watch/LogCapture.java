package com.noleme.flow.playground.engine.activation.watch;

import com.noleme.flow.connect.module.run.StepPath;
import org.jboss.logmanager.ExtLogRecord;

import java.util.logging.Handler;
import java.util.logging.LogRecord;

/**
 * Gives an activation what is logged on its threads. The server's own log has it too.
 */
public final class LogCapture extends Handler
{
    /** That of this thread, and of those it starts. */
    public static final InheritableThreadLocal<ActivationLog> CURRENT = new InheritableThreadLocal<>();

    @Override
    public void publish(LogRecord line)
    {
        var log = CURRENT.get();
        if (log == null)
            return;
        var text = line instanceof ExtLogRecord full ? full.getFormattedMessage() : line.getMessage();
        log.add(line.getLevel().getName(), StepPath.stepOf(String.valueOf(text)).orElse(""), line.getThrown() == null ? text : text + ": " + line.getThrown());
    }

    @Override
    public void flush() {}

    @Override
    public void close() {}
}
