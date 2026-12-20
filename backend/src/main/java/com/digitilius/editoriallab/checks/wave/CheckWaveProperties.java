// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.wave;

import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "editorial.checks")
public class CheckWaveProperties {

    /** Keys {@code "1"} and {@code "2"}; values are comma-separated {@link com.digitilius.editoriallab.entity.CheckType} ids. */
    private Map<String, String> waves = new HashMap<>();

    public Map<String, String> getWaves() {
        return waves;
    }

    public void setWaves(Map<String, String> waves) {
        this.waves = waves != null ? new HashMap<>(waves) : new HashMap<>();
    }
}