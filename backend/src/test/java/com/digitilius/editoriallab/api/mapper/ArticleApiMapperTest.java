// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.ArticleState;
import com.digitilius.editoriallab.api.generated.model.MemberRef;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.openapitools.jackson.nullable.JsonNullable;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArticleApiMapperTest {

    private final ArticleApiMapper mapper = new ArticleApiMapper(new ObjectMapper());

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

    @Test
    void handoverDirectionIsMappedInSummaryAndFullVersion() {
        Membership author = membership("Анна", "Авторова", MembershipRole.AUTHOR);
        Membership editor = membership("Маша", "Редакторова", MembershipRole.EDITOR);
        TextVersion version = version(VersionReason.HANDOVER, editor);
        version.setHandoverFrom(author);
        version.setHandoverTo(editor);

        var summary = mapper.toVersionSummary(version);
        assertThat(summary.getHandoverFrom().isPresent()).isTrue();
        assertThat(summary.getHandoverTo().isPresent()).isTrue();
        assertMemberRef(summary.getHandoverFrom().get(), author);
        assertMemberRef(summary.getHandoverTo().get(), editor);

        var fullVersion = mapper.toVersion(version);
        assertThat(fullVersion.getHandoverFrom().isPresent()).isTrue();
        assertThat(fullVersion.getHandoverTo().isPresent()).isTrue();
        assertMemberRef(fullVersion.getHandoverFrom().get(), author);
        assertMemberRef(fullVersion.getHandoverTo().get(), editor);
    }

    @Test
    void manualVersionMapsExplicitNullHandoverDirection() {
        Membership author = membership("Анна", "Авторова", MembershipRole.AUTHOR);
        TextVersion version = version(VersionReason.MANUAL, author);

        var summary = mapper.toVersionSummary(version);
        assertExplicitNull(summary.getHandoverFrom());
        assertExplicitNull(summary.getHandoverTo());

        var fullVersion = mapper.toVersion(version);
        assertExplicitNull(fullVersion.getHandoverFrom());
        assertExplicitNull(fullVersion.getHandoverTo());
    }

    private static TextVersion version(VersionReason reason, Membership committedBy) {
        TextVersion version = new TextVersion();
        version.setId(UUID.randomUUID());
        version.setNumber(1);
        version.setReason(reason);
        version.setAuthorKind(AuthorKind.HUMAN);
        version.setCreatedDate(OffsetDateTime.parse("2026-12-16T10:00:00Z"));
        version.setDocument("{\"type\":\"doc\"}");
        version.setCommittedBy(committedBy);
        version.setHash("a".repeat(64));
        return version;
    }

    private static Membership membership(String firstName, String lastName, MembershipRole role) {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setUsername(firstName.toLowerCase() + "-test");
        user.setFirstName(firstName);
        user.setLastName(lastName);
        Membership membership = new Membership();
        membership.setId(UUID.randomUUID());
        membership.setUser(user);
        membership.setRole(role);
        return membership;
    }

    private static void assertMemberRef(MemberRef ref, Membership membership) {
        assertThat(ref.getMembershipId()).isEqualTo(membership.getId());
        assertThat(ref.getUserId()).isEqualTo(membership.getUser().getId());
        assertThat(ref.getFullName()).isEqualTo(
                membership.getUser().getFirstName() + " " + membership.getUser().getLastName());
        assertThat(ref.getRole().getValue()).isEqualTo(membership.getRole().getId());
    }

    private static void assertExplicitNull(JsonNullable<MemberRef> ref) {
        assertThat(ref).isNotNull();
        assertThat(ref.isPresent()).isTrue();
        assertThat(ref.get()).isNull();
    }
}
