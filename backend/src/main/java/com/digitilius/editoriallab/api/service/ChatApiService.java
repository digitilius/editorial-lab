// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.ChatMessage;
import com.digitilius.editoriallab.api.generated.model.ChatMessageCreate;
import com.digitilius.editoriallab.api.mapper.ChatMessageApiMapper;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.service.chat.ChatNoActiveGenerationException;
import com.digitilius.editoriallab.service.chat.ChatGenerationInProgressException;
import com.digitilius.editoriallab.service.chat.ChatProposalConflictException;
import com.digitilius.editoriallab.service.chat.ChatProposalService;
import com.digitilius.editoriallab.service.chat.ChatProperties;
import com.digitilius.editoriallab.service.chat.ChatService;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service("editlab_ChatApiService")
public class ChatApiService {

    private final ArticleService articleService;
    private final MembershipService membershipService;
    private final ChatService chatService;
    private final ChatMessageApiMapper chatMessageApiMapper;
    private final ChatProperties chatProperties;
    private final ChatProposalService chatProposalService;

    public ChatApiService(
            ArticleService articleService,
            MembershipService membershipService,
            ChatService chatService,
            ChatMessageApiMapper chatMessageApiMapper,
            ChatProperties chatProperties,
            ChatProposalService chatProposalService) {
        this.articleService = articleService;
        this.membershipService = membershipService;
        this.chatService = chatService;
        this.chatMessageApiMapper = chatMessageApiMapper;
        this.chatProperties = chatProperties;
        this.chatProposalService = chatProposalService;
    }

    @Transactional(readOnly = true)
    public List<ChatMessage> listChat(UUID userId, UUID articleId, @Nullable OffsetDateTime after) {
        ensureArticleVisible(articleId);
        return chatService.listMessages(articleId, after).stream().map(chatMessageApiMapper::toApi).toList();
    }

    @Transactional
    public ChatMessage postChat(UUID userId, UUID articleId, ChatMessageCreate body) {
        if (body == null || body.getText() == null) {
            throw validation("text is required");
        }
        String text = body.getText().trim();
        if (text.isEmpty()) {
            throw validation("text is required");
        }
        if (text.length() > chatProperties.getMessageMaxChars()) {
            throw validation("text exceeds maximum length");
        }
        Article article = articleService.get(articleId)
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        UUID membershipId = membershipService
                .findMembershipId(userId, article.getOffice().getId())
                .orElseThrow(NotOfficeMemberException::new);

        try {
            ChatService.PostChatResult result =
                    chatService.postHumanMessage(userId, membershipId, article, body);
            if (result.httpError() != null) {
                throw result.httpError();
            }
            return chatMessageApiMapper.toApi(result.humanMessage());
        } catch (ChatGenerationInProgressException inProgress) {
            throw new ApiException(
                    HttpStatus.CONFLICT, ErrorCode.CONFLICT, "Chat generation already in progress");
        }
    }

    @Transactional
    public void cancelChat(UUID userId, UUID articleId) {
        ensureArticleVisible(articleId);
        try {
            chatService.cancel(articleId);
        } catch (ChatNoActiveGenerationException missing) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, "No active chat generation");
        }
    }

    @Transactional
    public ChatMessage decideProposal(UUID userId, UUID messageId, String decision) {
        if (!"accept".equals(decision) && !"reject".equals(decision)) {
            throw validation("decision must be accept or reject");
        }
        com.digitilius.editoriallab.entity.ChatMessage message = chatService.requireMessage(messageId);
        UUID articleId = message.getArticle().getId();
        articleService.get(articleId).orElseThrow(() -> new ArticleNotFoundException(articleId));
        membershipService
                .findMembershipId(userId, message.getOffice().getId())
                .orElseThrow(() -> new ArticleNotFoundException(articleId));
        try {
            com.digitilius.editoriallab.entity.ChatMessage updated =
                    chatProposalService.decideProposal(messageId, "accept".equals(decision));
            return chatMessageApiMapper.toApi(updated);
        } catch (ChatProposalConflictException conflict) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, conflict.getMessage());
        }
    }

    private void ensureArticleVisible(UUID articleId) {
        articleService.get(articleId).orElseThrow(() -> new ArticleNotFoundException(articleId));
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }
}