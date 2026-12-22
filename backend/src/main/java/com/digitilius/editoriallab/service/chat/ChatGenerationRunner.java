// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.checks.llm.PlatformWriterSchemaLoader;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.events.DomainEventSsePublisher;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.llm.LlmStream;
import com.digitilius.editoriallab.api.mapper.ChatMessageApiMapper;
import io.jmix.core.DataManager;
import io.jmix.core.TimeSource;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

@Component("editlab_ChatGenerationRunner")
public class ChatGenerationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(ChatGenerationRunner.class);
    private static final int DETECTION_CHAR_BUDGET = 8;

    private final DataManager dataManager;
    private final TimeSource timeSource;
    private final SystemAuthenticator systemAuthenticator;
    private final DomainEventSsePublisher ssePublisher;
    private final ChatMessageApiMapper chatMessageApiMapper;
    private final CompositeChatPostStep postStep;
    private final ObjectMapper objectMapper;
    private final PlatformWriterSchemaLoader schemaLoader;
    private final ChatGenerationRegistry registry;
    private final ExecutorService chatExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public ChatGenerationRunner(
            DataManager dataManager,
            TimeSource timeSource,
            SystemAuthenticator systemAuthenticator,
            DomainEventSsePublisher ssePublisher,
            ChatMessageApiMapper chatMessageApiMapper,
            CompositeChatPostStep postStep,
            ObjectMapper objectMapper,
            PlatformWriterSchemaLoader schemaLoader,
            ChatGenerationRegistry registry) {
        this.dataManager = dataManager;
        this.timeSource = timeSource;
        this.systemAuthenticator = systemAuthenticator;
        this.ssePublisher = ssePublisher;
        this.chatMessageApiMapper = chatMessageApiMapper;
        this.postStep = postStep;
        this.objectMapper = objectMapper;
        this.schemaLoader = schemaLoader;
        this.registry = registry;
    }

    public void startAfterCommit(GenerationStart start) {
        chatExecutor.execute(() -> systemAuthenticator.withSystem(() -> {
            runGeneration(start);
            return null;
        }));
    }

    public record GenerationStart(
            UUID articleId,
            UUID officeId,
            UUID initiatorUserId,
            UUID membershipId,
            UUID humanMessageId,
            UUID agentMessageId,
            String correlationId) {}

    private void runGeneration(GenerationStart start) {
        ActiveChatGeneration active = registry.get(start.articleId()).orElse(null);
        if (active == null || active.stream() == null) {
            return;
        }
        LlmStream stream = active.stream();
        StringBuilder accumulated = new StringBuilder();
        AtomicBoolean detectionDone = new AtomicBoolean(false);
        AtomicBoolean jsonMode = new AtomicBoolean(false);
        AtomicBoolean finalized = new AtomicBoolean(false);

        Disposable subscription = stream.tokens().subscribe(
                token -> {
                    if (token == null) {
                        return;
                    }
                    accumulated.append(token);
                    if (!detectionDone.get()) {
                        Boolean detected = detectJsonMode(accumulated.toString());
                        if (detected == null) {
                            return;
                        }
                        detectionDone.set(true);
                        jsonMode.set(detected);
                        if (!detected) {
                            // Flush everything buffered while the prefix was inspected, not just this token.
                            emitDelta(active, start, accumulated.toString());
                        }
                        return;
                    }
                    if (!jsonMode.get()) {
                        emitDelta(active, start, token);
                    }
                },
                error -> maybeFinalize(
                        start, active, accumulated.toString(), null, true, finalized, jsonMode.get()),
                () -> stream.completion().subscribe(
                        result -> maybeFinalize(
                                start,
                                active,
                                accumulated.toString(),
                                result,
                                false,
                                finalized,
                                jsonMode.get()),
                        completionError -> maybeFinalize(
                                start,
                                active,
                                accumulated.toString(),
                                null,
                                true,
                                finalized,
                                jsonMode.get())));
        active.setTokenSubscription(subscription);
    }

    private void maybeFinalize(
            GenerationStart start,
            ActiveChatGeneration active,
            String rawText,
            @Nullable LlmResult<String> result,
            boolean failed,
            AtomicBoolean finalized,
            boolean jsonModeHint) {
        if (!finalized.compareAndSet(false, true)) {
            return;
        }
        // Stream callbacks run on reactor/provider threads without authentication; persist as system.
        systemAuthenticator.withSystem(() -> {
            finalizeGeneration(start, active, rawText, result, failed, jsonModeHint);
            return null;
        });
    }

    private void emitDelta(ActiveChatGeneration active, GenerationStart start, String delta) {
        int seq = active.seq().incrementAndGet();
        ssePublisher.publishChatDelta(
                start.initiatorUserId(), start.officeId(), start.articleId(), active.agentMessageId(), seq, delta);
    }

    private void finalizeGeneration(
            GenerationStart start,
            ActiveChatGeneration active,
            String rawText,
            @Nullable LlmResult<String> result,
            boolean failed,
            boolean jsonModeHint) {
        try {
            boolean cancelled = active.stream() != null && active.stream().interrupted();
            boolean streamError = failed && !cancelled;
            String bodyText = rawText == null ? "" : rawText;
            JsonNode parsed = null;
            boolean jsonMode = jsonModeHint || looksLikeJsonPayload(bodyText);
            if (active.seq().get() == 0 && !jsonMode && !streamError && !bodyText.isEmpty()) {
                // Short plain answer that ended before the detection budget: flush it as one delta.
                emitDelta(active, start, bodyText);
            }

            if (jsonMode && !cancelled && !streamError) {
                parsed = tryParseStructured(bodyText);
                if (parsed != null && parsed.hasNonNull("text")) {
                    bodyText = parsed.get("text").asString("");
                    active.seq().set(0);
                    if (!bodyText.isEmpty()) {
                        emitDelta(active, start, bodyText);
                    }
                }
            }

            if (streamError) {
                bodyText = ChatLlmExceptionMapper.AGENT_ERROR_MESSAGE_RU;
                parsed = null;
            }

            ChatMessage human = dataManager.load(ChatMessage.class).id(start.humanMessageId()).one();
            Article article = dataManager.load(Article.class).id(start.articleId()).one();
            EditorialOffice office = article.getOffice();

            ChatMessage agent = dataManager.create(ChatMessage.class);
            agent.setId(start.agentMessageId());
            agent.setArticle(article);
            agent.setOffice(office);
            agent.setAuthorKind(AuthorKind.AGENT);
            agent.setMembership(null);
            agent.setText(bodyText);
            agent.setInterrupted(cancelled);
            agent.setAt(timeSource.now().toOffsetDateTime());
            if (result != null && result.promptVersionId() != null) {
                dataManager.load(PromptVersion.class).id(result.promptVersionId()).optional()
                        .ifPresent(agent::setPromptVersion);
            }
            dataManager.save(agent);

            boolean runPostSteps = !cancelled && !streamError;
            if (runPostSteps) {
                ChatPostStepContext ctx = new ChatPostStepContext(
                        article,
                        office,
                        start.initiatorUserId(),
                        start.membershipId(),
                        human,
                        agent,
                        bodyText,
                        result,
                        cancelled,
                        streamError,
                        cancelled,
                        parsed);
                try {
                    postStep.run(ctx);
                } catch (Exception postFailure) {
                    LOG.warn("event=chatPostStepFailed articleId={} agentMessageId={}", start.articleId(), agent.getId());
                }
            }

            var apiMessage = chatMessageApiMapper.toApi(agent);
            ssePublisher.publishChatMessage(
                    start.initiatorUserId(), start.officeId(), start.articleId(), agent.getId(), apiMessage);
        } catch (RuntimeException finalizeFailure) {
            LOG.warn("event=chatFinalizeFailed articleId={} type={}", start.articleId(), finalizeFailure.getClass().getName(), finalizeFailure);
            throw finalizeFailure;
        } finally {
            Disposable sub = active.tokenSubscription();
            if (sub != null && !sub.isDisposed()) {
                sub.dispose();
            }
            registry.remove(start.articleId());
        }
    }

    private @Nullable Boolean detectJsonMode(String accumulated) {
        int nonWs = 0;
        for (int i = 0; i < accumulated.length(); i++) {
            char c = accumulated.charAt(i);
            if (Character.isWhitespace(c)) {
                continue;
            }
            nonWs++;
            if (c == '{') {
                return true;
            }
            if (c == '`') {
                return true;
            }
            if (nonWs >= DETECTION_CHAR_BUDGET) {
                return false;
            }
            if (c != '`' && c != 'j' && c != 's' && c != 'o' && c != 'n') {
                return false;
            }
        }
        return null;
    }

    private boolean looksLikeJsonPayload(String text) {
        String trimmed = text.trim();
        return trimmed.startsWith("{") || trimmed.startsWith("```");
    }

    private @Nullable JsonNode tryParseStructured(String rawText) {
        String payload = stripMarkdownFence(rawText.trim());
        try {
            JsonNode node = objectMapper.readTree(payload);
            if (node != null && node.isObject()) {
                schemaLoader.load("chat-structured");
                LOG.info("event=chatStructuredFallback correlationId=chat-parse");
                return node;
            }
        } catch (RuntimeException ignored) {
            // use raw text
        }
        return null;
    }

    private static String stripMarkdownFence(String text) {
        if (!text.startsWith("```")) {
            return text;
        }
        int firstNewline = text.indexOf('\n');
        if (firstNewline < 0) {
            return text;
        }
        String inner = text.substring(firstNewline + 1);
        int close = inner.lastIndexOf("```");
        if (close >= 0) {
            inner = inner.substring(0, close);
        }
        return inner.trim();
    }
}