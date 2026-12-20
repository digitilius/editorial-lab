// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.guard;

import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingType;
import java.util.Map;

/** Russian UI strings for {@link Blocker#title}. */
public final class BlockerTitles {

    private static final int FINDING_TITLE_MAX = 120;

    private static final Map<CheckType, String> CHECK_TYPE_RU = Map.of(
            CheckType.TYPOGRAPHY, "типографика",
            CheckType.STYLE, "стиль",
            CheckType.GLOSSARY, "глоссарий",
            CheckType.REQUIREMENTS, "требования",
            CheckType.FACTS, "факты",
            CheckType.RISKS, "риски",
            CheckType.AI_SIGNAL, "ИИ-сигнал");

    private BlockerTitles() {}

    public static String forFinding(Finding finding) {
        String title = finding.getTitle() == null ? "" : finding.getTitle();
        if (title.length() > FINDING_TITLE_MAX) {
            title = title.substring(0, FINDING_TITLE_MAX) + "…";
        }
        FindingType type = finding.getType();
        if (type == null) {
            return title;
        }
        return switch (type) {
            case REQUIREMENT -> "Требование: " + title;
            case FACT -> "Факт: " + title;
            case GAP -> "Пробел: " + title;
            case COMMENT -> "Комментарий: " + title;
            default -> title;
        };
    }

    public static String forRun(CheckRun run) {
        CheckType type = run.getCheckType();
        String typeRu = type == null ? "проверка" : CHECK_TYPE_RU.getOrDefault(type, type.getId());
        if (run.getStatus() == CheckRunStatus.OUTDATED) {
            return "Проверка «" + typeRu + "»: устарела";
        }
        return "Проверка «" + typeRu + "»: не выполнена";
    }

    public static String forUnfinishedWave(int wave) {
        return "Волна " + wave + " проверок ещё не завершена";
    }
}