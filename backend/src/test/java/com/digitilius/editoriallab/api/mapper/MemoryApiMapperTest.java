// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialMemory;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.MemoryDecision;
import com.digitilius.editoriallab.entity.MemoryScope;
import com.digitilius.editoriallab.entity.User;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MemoryApiMapperTest {

    private final MemoryApiMapper mapper = new MemoryApiMapper(new ArticleApiMapper(new ObjectMapper()));

    @Test
    void mapsCreatedAtAndCreatedBy() {
        UUID memoryId = UUID.randomUUID();
        EditorialOffice office = new EditorialOffice();
        office.setId(UUID.randomUUID());
        office.setName("Office");
        office.setSlug("office");

        User user = new User();
        user.setId(UUID.randomUUID());
        user.setUsername("editor");

        Membership membership = new Membership();
        membership.setId(UUID.randomUUID());
        membership.setOffice(office);
        membership.setUser(user);
        membership.setRole(MembershipRole.EDITOR);
        membership.setActive(true);

        EditorialMemory entity = new EditorialMemory();
        entity.setId(memoryId);
        entity.setOffice(office);
        entity.setFingerprint("fp-1");
        entity.setCheckType(CheckType.STYLE);
        entity.setScope(MemoryScope.OFFICE);
        entity.setDecision(MemoryDecision.DO_NOT_SHOW);
        entity.setCreatedByMembership(membership);
        entity.setQuote("quoted text");
        OffsetDateTime createdAt = OffsetDateTime.parse("2026-01-15T10:00:00+03:00");
        entity.setCreatedDate(createdAt);

        var model = mapper.toEditorialMemory(entity);
        assertThat(model.getId()).isEqualTo(memoryId);
        assertThat(model.getFingerprint()).isEqualTo("fp-1");
        assertThat(model.getCheckType().getValue()).isEqualTo("style");
        assertThat(model.getScope().getValue()).isEqualTo("office");
        assertThat(model.getQuote()).isEqualTo("quoted text");
        assertThat(model.getCreatedAt()).isEqualTo(createdAt);
        assertThat(model.getCreatedBy().getFullName()).isEqualTo("editor");
    }
}