// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.AuthorKind;
import com.digitilius.editoriallab.api.generated.model.ChatMessage;
import com.digitilius.editoriallab.service.chat.ChatJsonSupport;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.stereotype.Component;

@Component("editlab_ChatMessageApiMapper")
public class ChatMessageApiMapper {

    private final ArticleApiMapper articleApiMapper;
    private final ChatJsonSupport chatJsonSupport;

    public ChatMessageApiMapper(ArticleApiMapper articleApiMapper, ChatJsonSupport chatJsonSupport) {
        this.articleApiMapper = articleApiMapper;
        this.chatJsonSupport = chatJsonSupport;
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
        model.setProposedChange(null);
        model.setProposalStatus(null);
        if (entity.getInterrupted() != null) {
            model.setInterrupted(entity.getInterrupted());
        }
        if (entity.getPromptVersion() != null && entity.getPromptVersion().getId() != null) {
            model.setPromptVersionId(JsonNullable.of(entity.getPromptVersion().getId()));
        }
        return model;
    }
}