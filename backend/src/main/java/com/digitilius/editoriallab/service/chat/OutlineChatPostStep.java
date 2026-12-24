// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.checks.input.SourceDocTextProvider;
import com.digitilius.editoriallab.checks.llm.PlatformWriterSchemaLoader;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.llm.CallContext;
import com.digitilius.editoriallab.llm.JsonSchema;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.LlmGateway;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.service.OfficeStyleguideService;
import com.digitilius.editoriallab.service.OutlineService;
import com.digitilius.editoriallab.service.OutlineState;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component("editlab_OutlineChatPostStep")
public class OutlineChatPostStep implements ChatPostStep {

    private static final Logger LOG = LoggerFactory.getLogger(OutlineChatPostStep.class);

    private final LlmGateway llmGateway;
    private final OutlineService outlineService;
    private final PlatformWriterSchemaLoader schemaLoader;
    private final SourceDocTextProvider sourceDocTextProvider;
    private final ObjectMapper objectMapper;
    private final SystemAuthenticator systemAuthenticator;
    private final OfficeStyleguideService officeStyleguideService;

    public OutlineChatPostStep(
            LlmGateway llmGateway,
            OutlineService outlineService,
            PlatformWriterSchemaLoader schemaLoader,
            SourceDocTextProvider sourceDocTextProvider,
            ObjectMapper objectMapper,
            SystemAuthenticator systemAuthenticator,
            OfficeStyleguideService officeStyleguideService) {
        this.llmGateway = llmGateway;
        this.outlineService = outlineService;
        this.schemaLoader = schemaLoader;
        this.sourceDocTextProvider = sourceDocTextProvider;
        this.objectMapper = objectMapper;
        this.systemAuthenticator = systemAuthenticator;
        this.officeStyleguideService = officeStyleguideService;
    }

    @Override
    public void run(ChatPostStepContext ctx) throws Exception {
        if (ctx.streamError() || ctx.interrupted() || ctx.cancelled()) {
            return;
        }
        if (ctx.article().getSource() != ArticleSource.WRITER) {
            return;
        }
        OutlineState outline = outlineService.getForArticle(ctx.article().getId()).orElse(null);
        if (!isOutlineEmpty(outline)) {
            return;
        }

        systemAuthenticator.withSystem(() -> {
            try {
                runOutlineCall(ctx, outline);
            } catch (Exception e) {
                LOG.warn(
                        "event=outlineChatPostStepFailed articleId={} correlationId=outline-chat",
                        ctx.article().getId());
            }
            return null;
        });
    }

    private void runOutlineCall(ChatPostStepContext ctx, OutlineState outline) throws LlmException {
        String requirements = ctx.article().getRequirementsText() == null ? "" : ctx.article().getRequirementsText();
        String lastHuman = ctx.humanMessage().getText() == null ? "" : ctx.humanMessage().getText();
        String assignment = (requirements + "\n\n" + lastHuman).trim();

        Map<String, Object> vars = new HashMap<>();
        vars.put("assignment", assignment);
        vars.put("sources", buildSourcesVar(ctx.article().getId()));
        UUID officeId = ctx.office().getId();
        vars.put("style", officeStyleguideService.renderPromptBlock(officeId));

        JsonSchema schema = schemaLoader.load("writer-outline");
        LlmRequest<JsonNode> req = new LlmRequest<>(
                "writer.outline",
                vars,
                List.of(),
                JsonNode.class,
                schema,
                null,
                null);
        UUID articleId = ctx.article().getId();
        CallContext callContext = new CallContext(
                officeId,
                articleId,
                null,
                null,
                ctx.membershipId(),
                Purpose.CHAT,
                "chat-outline-" + articleId);

        LlmResult<JsonNode> result = llmGateway.call(callContext, req);
        int revision = outline == null ? 0 : outline.revision();
        outlineService.saveFromAgent(articleId, revision, result.value());
    }

    private String buildSourcesVar(UUID articleId) {
        try {
            List<SourceDocText> sources = sourceDocTextProvider.textsForArticle(articleId, null);
            List<Map<String, String>> payload = new ArrayList<>();
            for (SourceDocText source : sources) {
                if (source == null || source.plainText() == null || source.plainText().isBlank()) {
                    continue;
                }
                Map<String, String> row = new LinkedHashMap<>();
                row.put("id", source.sourceDocumentId().toString());
                row.put("title", source.title() == null ? "" : source.title());
                row.put("text", source.plainText().trim());
                payload.add(row);
            }
            return objectMapper.writeValueAsString(payload);
        } catch (JacksonException e) {
            return "[]";
        }
    }

    private static boolean isOutlineEmpty(OutlineState outline) {
        if (outline == null) {
            return true;
        }
        boolean thesisBlank = outline.thesis() == null || outline.thesis().isBlank();
        return thesisBlank && (outline.items() == null || outline.items().isEmpty());
    }
}