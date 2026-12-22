// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.api.generated.model.ChatMessageCreate;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.events.DomainEventSsePublisher;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmGateway;
import com.digitilius.editoriallab.llm.LlmStream;
import com.digitilius.editoriallab.api.mapper.ChatMessageApiMapper;
import io.jmix.core.DataManager;
import io.jmix.core.TimeSource;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service("editlab_ChatService")
public class ChatService {

    private final DataManager dataManager;
    private final TimeSource timeSource;
    private final ChatProperties chatProperties;
    private final ChatGenerationRegistry registry;
    private final ChatContextBuilder contextBuilder;
    private final LlmGateway llmGateway;
    private final ChatLlmExceptionMapper llmExceptionMapper;
    private final ChatJsonSupport chatJsonSupport;
    private final ChatGenerationRunner generationRunner;
    private final DomainEventSsePublisher ssePublisher;
    private final ChatMessageApiMapper chatMessageApiMapper;

    public ChatService(
            DataManager dataManager,
            TimeSource timeSource,
            ChatProperties chatProperties,
            ChatGenerationRegistry registry,
            ChatContextBuilder contextBuilder,
            LlmGateway llmGateway,
            ChatLlmExceptionMapper llmExceptionMapper,
            ChatJsonSupport chatJsonSupport,
            ChatGenerationRunner generationRunner,
            DomainEventSsePublisher ssePublisher,
            ChatMessageApiMapper chatMessageApiMapper) {
        this.dataManager = dataManager;
        this.timeSource = timeSource;
        this.chatProperties = chatProperties;
        this.registry = registry;
        this.contextBuilder = contextBuilder;
        this.llmGateway = llmGateway;
        this.llmExceptionMapper = llmExceptionMapper;
        this.chatJsonSupport = chatJsonSupport;
        this.generationRunner = generationRunner;
        this.ssePublisher = ssePublisher;
        this.chatMessageApiMapper = chatMessageApiMapper;
    }

    @Transactional(readOnly = true)
    public ChatMessage requireMessage(UUID messageId) {
        return dataManager.load(ChatMessage.class)
                .id(messageId)
                .optional()
                .orElseThrow(() -> new ChatMessageNotFoundException(messageId));
    }

    @Transactional(readOnly = true)
    public List<ChatMessage> listMessages(UUID articleId, @Nullable OffsetDateTime after) {
        String query = "select m from editlab_ChatMessage m where m.article.id = :articleId";
        if (after != null) {
            query += " and m.at > :after";
        }
        query += " order by m.at asc, m.id asc";
        var loader = dataManager.load(ChatMessage.class).query(query).parameter("articleId", articleId);
        if (after != null) {
            loader.parameter("after", after);
        }
        return loader.list();
    }

    @Transactional
    public PostChatResult postHumanMessage(
            UUID initiatorUserId,
            UUID membershipId,
            Article article,
            ChatMessageCreate body) {
        String text = body.getText() == null ? "" : body.getText().trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("text is required");
        }
        if (text.length() > chatProperties.getMessageMaxChars()) {
            throw new IllegalArgumentException("text exceeds maximum length");
        }

        UUID articleId = article.getId();
        UUID agentMessageId = UUID.randomUUID();
        ActiveChatGeneration active =
                new ActiveChatGeneration(agentMessageId, initiatorUserId, membershipId);
        registry.reserve(articleId, active);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            // A rolled back request must not leave the article blocked with 409 forever.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        registry.remove(articleId);
                    }
                }
            });
        }

        ChatMessage human = persistHumanMessage(article, membershipId, body, text);

        ChatContextBuilder.BuiltChatRequest built = contextBuilder.build(article, human);
        String correlationId = "chat-" + articleId + "-" + human.getId();
        CallContext callContext = new CallContext(
                article.getOffice().getId(),
                articleId,
                null,
                null,
                membershipId,
                Purpose.CHAT,
                correlationId);

        try {
            LlmStream stream = llmGateway.stream(callContext, built.request());
            active.attachStream(stream);
        } catch (LlmException ex) {
            registry.remove(articleId);
            return llmExceptionMapper.toSyncStartException(ex)
                    .map(PostChatResult::httpError)
                    .orElseGet(() -> persistStartErrorAndReturnHuman(
                            article, initiatorUserId, membershipId, agentMessageId, human));
        }

        scheduleRunner(article, initiatorUserId, membershipId, human.getId(), agentMessageId, correlationId);
        return PostChatResult.accepted(human);
    }

    public void cancel(UUID articleId) {
        ActiveChatGeneration active = registry.get(articleId)
                .orElseThrow(() -> new ChatNoActiveGenerationException(articleId));
        LlmStream stream = active.stream();
        if (stream != null) {
            stream.cancel();
        }
    }

    private ChatMessage persistHumanMessage(Article article, UUID membershipId, ChatMessageCreate body, String text) {
        Membership membership = dataManager.load(Membership.class).id(membershipId).one();
        OffsetDateTime now = timeSource.now().toOffsetDateTime();
        ChatMessage human = dataManager.create(ChatMessage.class);
        human.setArticle(article);
        human.setOffice(article.getOffice());
        human.setAuthorKind(AuthorKind.HUMAN);
        human.setMembership(membership);
        human.setText(text);
        human.setBlockRefs(chatJsonSupport.serializeStringList(body.getBlockRefs()));
        human.setFindingRefs(chatJsonSupport.serializeUuidList(body.getFindingRefs()));
        human.setInterrupted(false);
        human.setAt(now);
        return dataManager.save(human);
    }

    private PostChatResult persistStartErrorAndReturnHuman(
            Article article,
            UUID initiatorUserId,
            UUID membershipId,
            UUID agentMessageId,
            ChatMessage human) {
        ChatMessage agent = dataManager.create(ChatMessage.class);
        agent.setId(agentMessageId);
        agent.setArticle(article);
        agent.setOffice(article.getOffice());
        agent.setAuthorKind(AuthorKind.AGENT);
        agent.setMembership(null);
        agent.setText(ChatLlmExceptionMapper.AGENT_ERROR_MESSAGE_RU);
        agent.setInterrupted(false);
        agent.setAt(timeSource.now().toOffsetDateTime());
        dataManager.save(agent);

        var apiMessage = chatMessageApiMapper.toApi(agent);
        ssePublisher.publishChatMessage(
                initiatorUserId, article.getOffice().getId(), article.getId(), agent.getId(), apiMessage);
        return PostChatResult.accepted(human);
    }

    private void scheduleRunner(
            Article article,
            UUID initiatorUserId,
            UUID membershipId,
            UUID humanMessageId,
            UUID agentMessageId,
            String correlationId) {
        ChatGenerationRunner.GenerationStart start = new ChatGenerationRunner.GenerationStart(
                article.getId(),
                article.getOffice().getId(),
                initiatorUserId,
                membershipId,
                humanMessageId,
                agentMessageId,
                correlationId);
        Runnable launch = () -> generationRunner.startAfterCommit(start);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    launch.run();
                }
            });
        } else {
            launch.run();
        }
    }

    public record PostChatResult(ChatMessage humanMessage, @Nullable ApiException httpError) {
        static PostChatResult accepted(ChatMessage human) {
            return new PostChatResult(human, null);
        }

        static PostChatResult httpError(ApiException error) {
            return new PostChatResult(null, error);
        }
    }
}