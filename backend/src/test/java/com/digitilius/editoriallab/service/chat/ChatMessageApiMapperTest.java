// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.api.mapper.ChatMessageApiMapper;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.User;
import io.jmix.core.DataManager;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import org.junit.jupiter.api.Test;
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
        ChatMessageApiMapper mapper = new ChatMessageApiMapper(new ArticleApiMapper(objectMapper), chatJsonSupport);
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
        assertThat(api.getProposedChange()).isNull();
    }
}