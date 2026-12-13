// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.ArticleState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArticleApiMapperTest {

    @ParameterizedTest
    @EnumSource(value = com.digitilius.editoriallab.entity.ArticleState.class,
            names = {"VERIFIED", "AGREED", "CORRECTED"})
    void toApiStateRejectsStatesOutsideMvpContract(com.digitilius.editoriallab.entity.ArticleState state) {
        assertThatThrownBy(() -> ArticleApiMapper.toApiState(state))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Article state %s is outside the MVP API contract".formatted(state.name()));
    }

    @Test
    void toApiStateMapsMvpContractStates() {
        assertThat(ArticleApiMapper.toApiState(com.digitilius.editoriallab.entity.ArticleState.ASSIGNMENT))
                .isEqualTo(ArticleState.ASSIGNMENT);
        assertThat(ArticleApiMapper.toApiState(com.digitilius.editoriallab.entity.ArticleState.DRAFT))
                .isEqualTo(ArticleState.DRAFT);
        assertThat(ArticleApiMapper.toApiState(com.digitilius.editoriallab.entity.ArticleState.REVIEW))
                .isEqualTo(ArticleState.REVIEW);
        assertThat(ArticleApiMapper.toApiState(com.digitilius.editoriallab.entity.ArticleState.MEANING_CLOSED))
                .isEqualTo(ArticleState.MEANING_CLOSED);
        assertThat(ArticleApiMapper.toApiState(com.digitilius.editoriallab.entity.ArticleState.READY_TO_RELEASE))
                .isEqualTo(ArticleState.READY_TO_RELEASE);
        assertThat(ArticleApiMapper.toApiState(com.digitilius.editoriallab.entity.ArticleState.PUBLISHED))
                .isEqualTo(ArticleState.PUBLISHED);
        assertThat(ArticleApiMapper.toApiState(com.digitilius.editoriallab.entity.ArticleState.REJECTED))
                .isEqualTo(ArticleState.REJECTED);
    }

    @Test
    void stateFromApiAcceptsOnlyContractValues() {
        assertThat(ArticleApiMapper.stateFromApi("assignment"))
                .isEqualTo(com.digitilius.editoriallab.entity.ArticleState.ASSIGNMENT);
        assertThat(ArticleApiMapper.stateFromApi("draft"))
                .isEqualTo(com.digitilius.editoriallab.entity.ArticleState.DRAFT);
        assertThat(ArticleApiMapper.stateFromApi("review"))
                .isEqualTo(com.digitilius.editoriallab.entity.ArticleState.REVIEW);
        assertThat(ArticleApiMapper.stateFromApi("meaningClosed"))
                .isEqualTo(com.digitilius.editoriallab.entity.ArticleState.MEANING_CLOSED);
        assertThat(ArticleApiMapper.stateFromApi("readyToRelease"))
                .isEqualTo(com.digitilius.editoriallab.entity.ArticleState.READY_TO_RELEASE);
        assertThat(ArticleApiMapper.stateFromApi("published"))
                .isEqualTo(com.digitilius.editoriallab.entity.ArticleState.PUBLISHED);
        assertThat(ArticleApiMapper.stateFromApi("rejected"))
                .isEqualTo(com.digitilius.editoriallab.entity.ArticleState.REJECTED);

        assertThatThrownBy(() -> ArticleApiMapper.stateFromApi("verified"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}