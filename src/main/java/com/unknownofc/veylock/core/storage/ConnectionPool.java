// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.storage;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class ConnectionPool implements AutoCloseable {
    interface Factory {
        Connection open() throws SQLException;
    }

    interface Work<T> {
        T run(Connection c) throws SQLException;
    }

    private record Idle(Connection connection, long since) {
    }

    private final Factory factory;
    private final int max;
    private final LinkedBlockingDeque<Idle> idle = new LinkedBlockingDeque<>();
    private final AtomicInteger total = new AtomicInteger();
    private volatile boolean closed;

    ConnectionPool(Factory factory, int max) {
        this.factory = factory;
        this.max = max;
    }

    private Connection borrow() throws SQLException {
        if (closed) throw new SQLException("pool closed");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (true) {
            Idle i = idle.pollFirst();
            if (i != null) {
                Connection c = i.connection;
                boolean stale = System.currentTimeMillis() - i.since > 30_000;
                if (!stale || isAlive(c)) return c;
                discard(c);
                continue;
            }
            int t = total.get();
            if (t < max && total.compareAndSet(t, t + 1)) {
                try {
                    return factory.open();
                } catch (SQLException | RuntimeException e) {
                    total.decrementAndGet();
                    throw e;
                }
            }
            long wait = deadline - System.nanoTime();
            if (wait <= 0) throw new SQLException("Timed out waiting for a database connection");
            try {
                Idle w = idle.pollFirst(Math.min(wait, TimeUnit.MILLISECONDS.toNanos(250)), TimeUnit.NANOSECONDS);
                if (w != null) idle.offerFirst(w);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new SQLException("interrupted");
            }
        }
    }

    private static boolean isAlive(Connection c) {
        try {
            return !c.isClosed() && c.isValid(2);
        } catch (SQLException e) {
            return false;
        }
    }

    private void discard(Connection c) {
        total.decrementAndGet();
        try {
            c.close();
        } catch (SQLException ignored) {
        }
    }

    <T> T run(Work<T> work) throws SQLException {
        for (int attempt = 0; ; attempt++) {
            Connection c = borrow();
            boolean broken = false;
            try {
                return work.run(c);
            } catch (SQLException e) {
                String state = e.getSQLState();
                broken = (state != null && state.startsWith("08")) || !isAlive(c);
                if (!broken || attempt >= 1) throw e;
            } finally {
                if (broken || closed) discard(c);
                else idle.offerFirst(new Idle(c, System.currentTimeMillis()));
            }
        }
    }

    @Override
    public void close() {
        closed = true;
        Idle i;
        while ((i = idle.pollFirst()) != null) discard(i.connection);
    }
}
