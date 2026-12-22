// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.AuthorKind;
import com.digitilius.editoriallab.api.generated.model.ChatMessage;
import com.digitilius.editoriallab.api.generated.model.ProposedChange;
import com.digitilius.editoriallab.api.generated.model.ProposalStatus;
import com.digitilius.editoriallab.service.chat.ChatJsonSupport;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_ChatMessageApiMapper")
public class ChatMessageApiMapper {

    private final ArticleApiMapper articleApiMapper;
    private final ChatJsonSupport chatJsonSupport;
    private final ObjectMapper objectMapper;

    public ChatMessageApiMapper(
            ArticleApiMapper articleApiMapper, ChatJsonSupport chatJsonSupport, ObjectMapper objectMapper) {
        this.articleApiMapper = articleApiMapper;
        this.chatJsonSupport = chatJsonSupport;
        this.objectMapper = objectMapper;
    }

    public ChatMessage toApi(com.digitilius.editoriallab.entity.ChatMessage entity) {
        AuthorKind authorKind = entity.getAuthorKind() == null
                ? AuthorKind.HUMAN
                : AuthorKind.fromValue(entity.getAuthorKind().getId());
        ChatMessage model = new ChatMessage(entity.getId(), authorKind, entity.getText(), entity.getAt());
        if (entity.getMembership() != null) {
            model.setAuthor(JsonNullable.of(articleApiMapper.toMemberRef(entity.getMembership())));
        } else {
            model.setAuthor(JsonNullable.of(null));
        }
        model.setBlockRefs(chatJsonSupport.readStringList(entity.getBlockRefs()));
        model.setFindingRefs(chatJsonSupport.readUuidList(entity.getFindingRefs()));
        applyProposalFields(model, entity);
        if (entity.getInterrupted() != null) {
            model.setInterrupted(entity.getInterrupted());
        }
        if (entity.getPromptVersion() != null && entity.getPromptVersion().getId() != null) {
            model.setPromptVersionId(JsonNullable.of(entity.getPromptVersion().getId()));
        }
        return model;
    }

    private void applyProposalFields(ChatMessage model, com.digitilius.editoriallab.entity.ChatMessage entity) {
        String json = entity.getProposedChange();
        if (json == null || json.isBlank()) {
            model.setProposedChange(JsonNullable.of(null));
            model.setProposalStatus(JsonNullable.of(null));
            return;
        }
        try {
            ProposedChange parsed = objectMapper.readValue(json, ProposedChange.class);
            model.setProposedChange(JsonNullable.of(parsed));
        } catch (JacksonException e) {
            model.setProposedChange(JsonNullable.of(null));
            model.setProposalStatus(JsonNullable.of(null));
            return;
        }
        com.digitilius.editoriallab.entity.ProposalStatus status = entity.getProposalStatus();
        if (status == null) {
            model.setProposalStatus(JsonNullable.of(null));
            return;
        }
        model.setProposalStatus(JsonNullable.of(ProposalStatus.fromValue(status.getId())));
    }
}