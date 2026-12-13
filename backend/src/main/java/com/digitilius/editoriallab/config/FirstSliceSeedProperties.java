// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the first-slice database seed (step 1.2.7).
 * <p>
 * If a seed-user password is blank, that user is not created and a warning is logged. Passwords must
 * come from the environment in non-local deployments ({@code EDITORIAL_SEED_ANNA_PASSWORD},
 * {@code EDITORIAL_SEED_MASHA_PASSWORD}); see {@code deploy/.env.example}.
 */
@ConfigurationProperties(prefix = "editorial.seed")
public class FirstSliceSeedProperties {

    private boolean enabled = true;

    private String officeName = "Editorial Lab";

    private String officeSlug = "editorial-lab";

    /**
     * Bound to {@code EDITORIAL_SEED_ANNA_PASSWORD}.
     */
    private String annaPassword = "";

    /**
     * Bound to {@code EDITORIAL_SEED_MASHA_PASSWORD}.
     */
    private String mashaPassword = "";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getOfficeName() {
        return officeName;
    }

    public void setOfficeName(String officeName) {
        this.officeName = officeName;
    }

    public String getOfficeSlug() {
        return officeSlug;
    }

    public void setOfficeSlug(String officeSlug) {
        this.officeSlug = officeSlug;
    }

    public String getAnnaPassword() {
        return annaPassword;
    }

    public void setAnnaPassword(String annaPassword) {
        this.annaPassword = annaPassword;
    }

    public String getMashaPassword() {
        return mashaPassword;
    }

    public void setMashaPassword(String mashaPassword) {
        this.mashaPassword = mashaPassword;
    }
}