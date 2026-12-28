// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.Duration;

@ConfigurationProperties(prefix = "editorial.onboarding")
public class OnboardingInviteProperties {

    private BigDecimal defaultMonthlyLimitRub;

    private final InviteAccept inviteAccept = new InviteAccept();

    public BigDecimal getDefaultMonthlyLimitRub() {
        return defaultMonthlyLimitRub;
    }

    public void setDefaultMonthlyLimitRub(BigDecimal defaultMonthlyLimitRub) {
        this.defaultMonthlyLimitRub = defaultMonthlyLimitRub;
    }

    public InviteAccept getInviteAccept() {
        return inviteAccept;
    }

    public static final class InviteAccept {

        private final RateLimit rateLimit = new RateLimit();

        public RateLimit getRateLimit() {
            return rateLimit;
        }
    }

    public static final class RateLimit {

        private int maxAttempts = 10;

        private Duration window = Duration.ofMinutes(10);

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public Duration getWindow() {
            return window;
        }

        public void setWindow(Duration window) {
            this.window = window;
        }
    }
}