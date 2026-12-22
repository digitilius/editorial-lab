// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.api.mapper.ChatMessageApiMapper;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.ProposalStatus;
import com.digitilius.editoriallab.entity.User;
import io.jmix.core.DataManager;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import org.junit.jupiter.api.Test;
import org.openapitools.jackson.nullable.JsonNullable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class ChatMessageApiMapperTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    ChatJsonSupport chatJsonSupport;

    @Test
    void mapsHumanMessageWithJsonRefs() {
        ChatMessageApiMapper mapper =
                new ChatMessageApiMapper(new ArticleApiMapper(objectMapper), chatJsonSupport, objectMapper);
        ChatMessage entity = dataManager.create(ChatMessage.class);
        entity.setId(UUID.randomUUID());
        entity.setAuthorKind(AuthorKind.HUMAN);
        Membership membership = dataManager.create(Membership.class);
        User user = dataManager.create(User.class);
        user.setUsername("chat-mapper-" + System.nanoTime());
        dataManager.save(user);
        membership.setUser(user);
        entity.setMembership(membership);
        entity.setText("hello");
        entity.setBlockRefs("[\"b1\"]");
        entity.setFindingRefs("[\"" + UUID.randomUUID() + "\"]");
        entity.setAt(OffsetDateTime.parse("2030-01-01T00:00:00Z"));

        var api = mapper.toApi(entity);
        assertThat(api.getAuthorKind().getValue()).isEqualTo("human");
        assertThat(api.getBlockRefs()).containsExactly("b1");
        assertThat(api.getFindingRefs()).hasSize(1);
        assertThat(api.getProposedChange()).isEqualTo(JsonNullable.of(null));
    }

    @Test
    void roundTripsProposedChangeAndStatus() throws Exception {
        ChatMessageApiMapper mapper =
                new ChatMessageApiMapper(new ArticleApiMapper(objectMapper), chatJsonSupport, objectMapper);
        ChatMessage entity = dataManager.create(ChatMessage.class);
        entity.setId(UUID.randomUUID());
        entity.setAuthorKind(AuthorKind.AGENT);
        entity.setText("agent");
        entity.setAt(OffsetDateTime.parse("2030-01-01T00:00:00Z"));
        String payload = """
                {"anchors":[{"versionId":"6f1c0000-0000-4000-8000-000000000001",\
                "blockId":"b_p1a0000002","start":0,"end":1,"quote":"K","status":"exact"}],\
                "replacement":{"type":"doc","attrs":{"schemaVersion":1},"content":[]}}\
                """;
        entity.setProposedChange(payload);
        entity.setProposalStatus(ProposalStatus.OPEN);

        var api = mapper.toApi(entity);
        assertThat(api.getProposedChange().isPresent()).isTrue();
        assertThat(api.getProposedChange().get().getAnchors()).hasSize(1);
        assertThat(api.getProposalStatus()).isEqualTo(JsonNullable.of(
                com.digitilius.editoriallab.api.generated.model.ProposalStatus.OPEN));
    }

    @Test
    void corruptProposedChangeJsonClearsApiFields() {
        ChatMessageApiMapper mapper =
                new ChatMessageApiMapper(new ArticleApiMapper(objectMapper), chatJsonSupport, objectMapper);
        ChatMessage entity = dataManager.create(ChatMessage.class);
        entity.setId(UUID.randomUUID());
        entity.setAuthorKind(AuthorKind.AGENT);
        entity.setText("agent");
        entity.setAt(OffsetDateTime.parse("2030-01-01T00:00:00Z"));
        entity.setProposedChange("{not-json");
        entity.setProposalStatus(ProposalStatus.OPEN);

        var api = mapper.toApi(entity);
        assertThat(api.getProposedChange()).isEqualTo(JsonNullable.of(null));
        assertThat(api.getProposalStatus()).isEqualTo(JsonNullable.of(null));
    }
}