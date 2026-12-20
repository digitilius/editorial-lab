// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import java.time.Duration;

/**
 * Tiny poll-until helper for integration tests (replaces an external Awaitility dependency).
 */
public final class Await {

    private Await() {
    }

    @FunctionalInterface
    public interface ThrowingCondition {
        boolean get() throws Exception;
    }

    public static void until(ThrowingCondition condition, Duration timeout, Duration pollInterval, String timeoutMessage) {
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        long pollNanos = Math.max(1, pollInterval.toNanos());
        AssertionError last = null;
        while (System.nanoTime() < deadlineNanos) {
            try {
                if (condition.get()) {
                    return;
                }
            } catch (AssertionError e) {
                last = e;
            } catch (Exception e) {
                last = new AssertionError("Condition threw", e);
            }
            sleep(pollNanos);
        }
        if (last != null) {
            throw new AssertionError(timeoutMessage, last);
        }
        throw new AssertionError(timeoutMessage);
    }

    private static void sleep(long nanos) {
        long millis = nanos / 1_000_000;
        int extraNanos = (int) (nanos % 1_000_000);
        try {
            Thread.sleep(millis, extraNanos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting", e);
        }
    }
}