// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.support;

import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.FindingType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FindingCheckTypeSupportTest {

    @Test
    void prefersRunCheckType() {
        Finding finding = new Finding();
        CheckRun run = new CheckRun();
        run.setCheckType(CheckType.FACTS);
        finding.setRun(run);
        finding.setType(FindingType.STYLE);

        assertThat(FindingCheckTypeSupport.resolve(finding)).isEqualTo(CheckType.FACTS);
    }

    @Test
    void mapsFindingTypeToCheckType() {
        Finding finding = new Finding();
        finding.setType(FindingType.REQUIREMENT);

        assertThat(FindingCheckTypeSupport.resolve(finding)).isEqualTo(CheckType.REQUIREMENTS);
    }

    @Test
    void gapAndCommentAreUnmappable() {
        Finding gap = new Finding();
        gap.setType(FindingType.GAP);
        Finding comment = new Finding();
        comment.setType(FindingType.COMMENT);

        assertThat(FindingCheckTypeSupport.resolve(gap)).isNull();
        assertThat(FindingCheckTypeSupport.resolve(comment)).isNull();
    }
}