/*
 * TweakGen - AI-powered hot-loadable server tweak manager
 * Copyright (C) 2026 TweakGen Contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package dev.tweakgen.http;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;

/**
 * In-memory ring buffer capturing recent log records for the HTTP diagnostics endpoint.
 */
public class LogBufferHandler extends Handler {

    private final int maxLines;
    private final Deque<String> buffer = new ArrayDeque<>();

    public LogBufferHandler(int maxLines) {
        this.maxLines = Math.max(10, maxLines);
    }

    @Override
    public synchronized void publish(LogRecord record) {
        if (record == null || !isLoggable(record)) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(Instant.ofEpochMilli(record.getMillis()))
                .append(" [").append(record.getLevel().getName()).append("] ")
                .append(record.getMessage());
        if (record.getThrown() != null) {
            StringWriter sw = new StringWriter();
            record.getThrown().printStackTrace(new PrintWriter(sw));
            sb.append('\n').append(sw);
        }
        if (buffer.size() >= maxLines) {
            buffer.removeFirst();
        }
        buffer.addLast(sb.toString());
    }

    public synchronized List<String> getRecent(int limit) {
        int count = Math.min(Math.max(1, limit), buffer.size());
        List<String> all = new ArrayList<>(buffer);
        return all.subList(all.size() - count, all.size());
    }

    @Override
    public void flush() {
    }

    @Override
    public void close() {
    }
}
