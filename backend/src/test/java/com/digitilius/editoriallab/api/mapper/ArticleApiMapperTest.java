// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.entity.ArticleState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArticleApiMapperTest {

    @ParameterizedTest
    @EnumSource(value = ArticleState.class, names = {"VERIFIED", "AGREED", "CORRECTED"})
    void toApiStateRejectsStatesOutsideMvpContract(ArticleState state) {
        assertThatThrownBy(() -> ArticleApiMapper.toApiState(state))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Article state %s is outside the MVP API contract".formatted(state.name()));
    }

    @Test
    void toApiStateMapsMvpContractStates() {
        assertThat(ArticleApiMapper.toApiState(ArticleState.ASSIGNMENT)).isEqualTo("assignment");
        assertThat(ArticleApiMapper.toApiState(ArticleState.DRAFT)).isEqualTo("draft");
        assertThat(ArticleApiMapper.toApiState(ArticleState.REVIEW)).isEqualTo("review");
        assertThat(ArticleApiMapper.toApiState(ArticleState.MEANING_CLOSED)).isEqualTo("meaningClosed");
        assertThat(ArticleApiMapper.toApiState(ArticleState.READY_TO_RELEASE)).isEqualTo("readyToRelease");
        assertThat(ArticleApiMapper.toApiState(ArticleState.PUBLISHED)).isEqualTo("published");
        assertThat(ArticleApiMapper.toApiState(ArticleState.REJECTED)).isEqualTo("rejected");
    }

    @Test
    void stateFromApiAcceptsOnlyContractValues() {
        assertThat(ArticleApiMapper.stateFromApi("assignment")).isEqualTo(ArticleState.ASSIGNMENT);
        assertThat(ArticleApiMapper.stateFromApi("draft")).isEqualTo(ArticleState.DRAFT);
        assertThat(ArticleApiMapper.stateFromApi("review")).isEqualTo(ArticleState.REVIEW);
        assertThat(ArticleApiMapper.stateFromApi("meaningClosed")).isEqualTo(ArticleState.MEANING_CLOSED);
        assertThat(ArticleApiMapper.stateFromApi("readyToRelease")).isEqualTo(ArticleState.READY_TO_RELEASE);
        assertThat(ArticleApiMapper.stateFromApi("published")).isEqualTo(ArticleState.PUBLISHED);
        assertThat(ArticleApiMapper.stateFromApi("rejected")).isEqualTo(ArticleState.REJECTED);

        assertThatThrownBy(() -> ArticleApiMapper.stateFromApi("verified"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}