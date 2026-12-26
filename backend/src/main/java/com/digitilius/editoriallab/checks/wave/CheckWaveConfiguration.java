// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.wave;

import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.Nullable;

@Configuration
@EnableConfigurationProperties(CheckWaveProperties.class)
public class CheckWaveConfiguration {

    private final CheckWaveProperties properties;
    private Map<String, List<CheckType>> configuredWaves = Map.of();

    public CheckWaveConfiguration(CheckWaveProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void validateAndCacheWaves() {
        Map<String, String> raw = properties.getWaves();
        if (raw == null || raw.isEmpty()) {
            configuredWaves = Map.of();
            return;
        }
        java.util.HashMap<String, List<CheckType>> built = new java.util.HashMap<>();
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            String key = entry.getKey();
            String propertyName = "editorial.checks.waves." + key;
            String csv = entry.getValue();
            if (csv == null || csv.isBlank()) {
                built.put(key, CheckWaveDefaults.copyWave(CheckWaveDefaults.defaultsForWaveKey(key)));
                continue;
            }
            List<CheckType> types = new ArrayList<>();
            for (String token : csv.split(",")) {
                String id = token.trim();
                if (id.isEmpty()) {
                    continue;
                }
                CheckType type = CheckType.fromId(id);
                if (type == null) {
                    throw new IllegalArgumentException(
                            "Unknown check type id \"" + id + "\" in " + propertyName);
                }
                types.add(type);
            }
            if (types.isEmpty()) {
                built.put(key, CheckWaveDefaults.copyWave(CheckWaveDefaults.defaultsForWaveKey(key)));
            } else {
                built.put(key, List.copyOf(types));
            }
        }
        configuredWaves = Map.copyOf(built);
    }

    public List<CheckType> configuredTypesForWave(int wave) {
        return configuredTypesForWave(ArticleCycleProcess.PROCESS_KEY, wave);
    }

    public List<CheckType> configuredTypesForWave(String processDefinitionKey, int wave) {
        if (TranslationCycleProcess.PROCESS_KEY.equals(processDefinitionKey)) {
            if (wave != 1) {
                throw new IllegalArgumentException(
                        "Translation cycle has only wave 1, got: " + wave);
            }
            String propertyKey = TranslationCycleProcess.PROCESS_KEY + ".1";
            List<CheckType> configured = configuredWaves.get(propertyKey);
            if (configured != null) {
                return configured;
            }
            return CheckWaveDefaults.TRANSLATION_WAVE_1;
        }
        if (!ArticleCycleProcess.PROCESS_KEY.equals(processDefinitionKey)) {
            throw new IllegalArgumentException("Unsupported process definition key: " + processDefinitionKey);
        }
        String key = String.valueOf(wave);
        if (wave != 1 && wave != 2) {
            throw new IllegalArgumentException("Wave must be 1 or 2, got: " + wave);
        }
        List<CheckType> configured = configuredWaves.get(key);
        if (configured != null) {
            return configured;
        }
        return CheckWaveDefaults.defaultsForWaveKey(key);
    }

    public List<CheckType> effectiveEnabledTypes(@Nullable OfficeSettings settings) {
        if (settings == null) {
            return CheckWaveDefaults.MVP_ENABLED_WHEN_UNSET;
        }
        List<String> parsed = ApiMapperSupport.parseEnabledChecks(settings.getEnabledChecks());
        if (parsed.isEmpty()) {
            return CheckWaveDefaults.MVP_ENABLED_WHEN_UNSET;
        }
        List<CheckType> enabled = new ArrayList<>(parsed.size());
        for (String id : parsed) {
            CheckType type = CheckType.fromId(id);
            if (type == null) {
                throw new IllegalStateException("Office settings contain unknown check type: " + id);
            }
            enabled.add(type);
        }
        return List.copyOf(enabled);
    }

    public List<CheckType> effectiveTypesForWave(int wave, @Nullable OfficeSettings settings) {
        return effectiveTypesForWave(ArticleCycleProcess.PROCESS_KEY, wave, settings);
    }

    public List<CheckType> effectiveTypesForWave(
            String processDefinitionKey, int wave, @Nullable OfficeSettings settings) {
        List<CheckType> waveTypes = configuredTypesForWave(processDefinitionKey, wave);
        LinkedHashSet<CheckType> enabled = new LinkedHashSet<>(effectiveEnabledTypes(settings));
        List<CheckType> intersection = new ArrayList<>();
        for (CheckType type : waveTypes) {
            if (enabled.contains(type)) {
                intersection.add(type);
            }
        }
        return List.copyOf(intersection);
    }
}