// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.security;

import com.digitilius.editoriallab.config.OnboardingInviteProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory sliding-window rate limiter for public invite acceptance (per client IP).
 */
@Component
public class InviteAcceptRateLimiter {

    private final Clock clock;
    private final int maxAttempts;
    private final Duration window;
    private final ConcurrentHashMap<String, Deque<Instant>> attemptsByClient = new ConcurrentHashMap<>();

    @Autowired
    public InviteAcceptRateLimiter(OnboardingInviteProperties properties) {
        this(Clock.systemUTC(), properties);
    }

    InviteAcceptRateLimiter(Clock clock, OnboardingInviteProperties properties) {
        this.clock = clock;
        this.maxAttempts = properties.getInviteAccept().getRateLimit().getMaxAttempts();
        this.window = properties.getInviteAccept().getRateLimit().getWindow();
    }

    /**
     * @return {@code true} when the attempt is allowed and recorded; {@code false} when rate-limited
     */
    public boolean tryAcquire(String clientKey) {
        Instant now = clock.instant();
        Deque<Instant> deque = attemptsByClient.computeIfAbsent(clientKey, ignored -> new ArrayDeque<>());
        synchronized (deque) {
            Instant cutoff = now.minus(window);
            while (!deque.isEmpty() && deque.peekFirst().isBefore(cutoff)) {
                deque.pollFirst();
            }
            if (deque.size() >= maxAttempts) {
                return false;
            }
            deque.addLast(now);
            return true;
        }
    }

    public void clear() {
        attemptsByClient.clear();
    }
}