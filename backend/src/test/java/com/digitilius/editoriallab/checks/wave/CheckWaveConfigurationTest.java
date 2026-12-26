// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.wave;

import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeSettings;
import io.jmix.core.DataManager;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
class CheckWaveConfigurationTest {

    @Autowired
    CheckWaveConfiguration configuration;

    @Autowired
    DataManager dataManager;

    @Test
    void defaultWavesMatchMvpComposition() {
        assertThat(configuration.configuredTypesForWave(1))
                .containsExactly(CheckType.TYPOGRAPHY, CheckType.GLOSSARY, CheckType.STYLE);
        assertThat(configuration.configuredTypesForWave(2))
                .containsExactly(CheckType.REQUIREMENTS, CheckType.FACTS);
    }

    @Test
    void nullSettingsUseMvpEnabledUnion() {
        assertThat(configuration.effectiveEnabledTypes(null))
                .containsExactlyElementsOf(CheckWaveDefaults.MVP_ENABLED_WHEN_UNSET);
    }

    @Test
    void blankEnabledChecksUseMvpDefault() {
        OfficeSettings settings = settingsWithEnabledChecks("");
        assertThat(configuration.effectiveEnabledTypes(settings))
                .containsExactlyElementsOf(CheckWaveDefaults.MVP_ENABLED_WHEN_UNSET);
    }

    @Test
    void officeSubsetIntersectsWaveOrder() {
        OfficeSettings settings = settingsWithEnabledChecks("typography,style");
        assertThat(configuration.effectiveTypesForWave(1, settings))
                .containsExactly(CheckType.TYPOGRAPHY, CheckType.STYLE);
    }

    @Test
    void propertyOverrideReplacesDefaultWaveList() {
        CheckWaveProperties properties = new CheckWaveProperties();
        properties.setWaves(Map.of("1", "typography,requirements"));
        CheckWaveConfiguration custom = new CheckWaveConfiguration(properties);
        ReflectionTestUtils.invokeMethod(custom, "validateAndCacheWaves");
        assertThat(custom.configuredTypesForWave(1))
                .containsExactly(CheckType.TYPOGRAPHY, CheckType.REQUIREMENTS);
    }

    @Test
    void invalidWavePropertyFailsAtStartup() {
        CheckWaveProperties properties = new CheckWaveProperties();
        properties.setWaves(Map.of("1", "not-a-check"));
        CheckWaveConfiguration custom = new CheckWaveConfiguration(properties);
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(custom, "validateAndCacheWaves"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("editorial.checks.waves.1")
                .hasMessageContaining("not-a-check");
    }

    @Test
    void translationWave1IncludesRequirementsAndRespectsOfficeSubset() {
        assertThat(configuration.configuredTypesForWave(TranslationCycleProcess.PROCESS_KEY, 1))
                .containsExactly(
                        CheckType.TYPOGRAPHY,
                        CheckType.GLOSSARY,
                        CheckType.STYLE,
                        CheckType.REQUIREMENTS);
        OfficeSettings settings = settingsWithEnabledChecks("typography,style,glossary,requirements");
        assertThat(configuration.effectiveTypesForWave(TranslationCycleProcess.PROCESS_KEY, 1, settings))
                .containsExactly(
                        CheckType.TYPOGRAPHY,
                        CheckType.GLOSSARY,
                        CheckType.STYLE,
                        CheckType.REQUIREMENTS);
        OfficeSettings noFacts = settingsWithEnabledChecks("typography,style,glossary,requirements");
        assertThat(configuration.effectiveTypesForWave(TranslationCycleProcess.PROCESS_KEY, 1, noFacts))
                .doesNotContain(CheckType.FACTS);
    }

    @Test
    void unsupportedWaveNumberRejected() {
        assertThatThrownBy(() -> configuration.configuredTypesForWave(3))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private OfficeSettings settingsWithEnabledChecks(String csv) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setEnabledChecks(csv);
        return settings;
    }
}