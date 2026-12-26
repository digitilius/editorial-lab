// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.wave;

import com.digitilius.editoriallab.entity.CheckType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

public final class CheckWaveDefaults {

    public static final List<CheckType> WAVE_1 =
            List.of(CheckType.TYPOGRAPHY, CheckType.GLOSSARY, CheckType.STYLE);

    public static final List<CheckType> WAVE_2 = List.of(CheckType.REQUIREMENTS, CheckType.FACTS);

    public static final List<CheckType> TRANSLATION_WAVE_1 =
            List.of(CheckType.TYPOGRAPHY, CheckType.GLOSSARY, CheckType.STYLE, CheckType.REQUIREMENTS);

    public static final List<CheckType> MVP_ENABLED_WHEN_UNSET;

    static {
        LinkedHashSet<CheckType> union = new LinkedHashSet<>();
        union.addAll(WAVE_1);
        union.addAll(WAVE_2);
        MVP_ENABLED_WHEN_UNSET = List.copyOf(union);
    }

    private CheckWaveDefaults() {}

    static List<CheckType> defaultsForWaveKey(String waveKey) {
        return switch (waveKey) {
            case "1" -> WAVE_1;
            case "2" -> WAVE_2;
            case "translationCycle.1" -> TRANSLATION_WAVE_1;
            default -> throw new IllegalArgumentException("Unsupported wave key: " + waveKey);
        };
    }

    static List<CheckType> copyWave(List<CheckType> wave) {
        return new ArrayList<>(wave);
    }
}