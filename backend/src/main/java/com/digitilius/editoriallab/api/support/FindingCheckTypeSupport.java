// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.support;

import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingType;
import org.springframework.lang.Nullable;

public final class FindingCheckTypeSupport {

    private FindingCheckTypeSupport() {
    }

    @Nullable
    public static CheckType resolve(Finding finding) {
        CheckRun run = finding.getRun();
        if (run != null && run.getCheckType() != null) {
            return run.getCheckType();
        }
        FindingType type = finding.getType();
        if (type == null) {
            return null;
        }
        return switch (type) {
            case TYPOGRAPHY -> CheckType.TYPOGRAPHY;
            case STYLE -> CheckType.STYLE;
            case GLOSSARY -> CheckType.GLOSSARY;
            case REQUIREMENT -> CheckType.REQUIREMENTS;
            case FACT -> CheckType.FACTS;
            case RISK -> CheckType.RISKS;
            case AI_SIGNAL -> CheckType.AI_SIGNAL;
            case GAP, COMMENT -> null;
        };
    }
}