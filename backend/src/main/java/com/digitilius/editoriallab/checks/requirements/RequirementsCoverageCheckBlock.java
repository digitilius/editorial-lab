// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.requirements;

import com.digitilius.editoriallab.checks.exception.BlockSkipException;
import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.llm.LlmCheckSupport;
import com.digitilius.editoriallab.checks.llm.LlmFingerprint;
import com.digitilius.editoriallab.checks.llm.LlmFindingDraftSupport;
import com.digitilius.editoriallab.checks.llm.LlmFindingDraftSupport.DropCounter;
import com.digitilius.editoriallab.checks.llm.RequirementsCoverageItem;
import com.digitilius.editoriallab.checks.llm.RequirementsCoverageLlmOutput;
import com.digitilius.editoriallab.checks.llm.RequirementsEvidenceQuote;
import com.digitilius.editoriallab.checks.model.AnchorDraft;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.model.BlockEngine;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.FindingDraft;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.entity.FindingType;
import com.digitilius.editoriallab.llm.LlmResult;
import com.digitilius.editoriallab.service.OfficeStyleguideService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_RequirementsCoverageCheckBlock")
@ConditionalOnProperty(
        prefix = "editorial-lab.checks.requirements.coverage",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class RequirementsCoverageCheckBlock implements CheckBlock {

    private static final String PROMPT_CODE = "check.requirements";
    private static final String SCHEMA_BASE_NAME = "requirements-coverage";

    private static final String TITLE_NOT_MET = "Требование не выполнено";
    private static final String TITLE_PARTLY = "Требование выполнено частично";
    private static final String DEFAULT_EXPL_NOT_MET =
            "В тексте статьи не найдено выполнение этого требования.";
    private static final String DEFAULT_EXPL_PARTLY = "Требование выполнено не полностью.";

    private static final BlockDescriptor DESCRIPTOR = new BlockDescriptor(
            "requirements.coverage",
            CheckType.REQUIREMENTS,
            BlockEngine.LLM,
            BlockScope.DOCUMENT,
            1,
            Set.of(PROMPT_CODE),
            Duration.ofMinutes(5),
            false);

    private final LlmCheckSupport llmCheckSupport;
    private final OfficeStyleguideService officeStyleguideService;
    private final ObjectMapper objectMapper;

    public RequirementsCoverageCheckBlock(
            LlmCheckSupport llmCheckSupport,
            OfficeStyleguideService officeStyleguideService,
            ObjectMapper objectMapper) {
        this.llmCheckSupport = llmCheckSupport;
        this.officeStyleguideService = officeStyleguideService;
        this.objectMapper = objectMapper;
    }

    @Override
    public BlockDescriptor descriptor() {
        return DESCRIPTOR;
    }

    @Override
    public BlockResult run(CheckInput input, BlockContext ctx) throws CheckBlockException {
        long started = System.nanoTime();

        String requirements = input.requirementsText();
        if (requirements == null || requirements.isBlank()) {
            throw new BlockSkipException(BlockSkipException.SKIPPED_NO_INPUT, "No requirements text");
        }
        if (!hasArticleText(input.blocks())) {
            throw new BlockSkipException(BlockSkipException.SKIPPED_NO_INPUT, "No article text blocks to analyze");
        }

        llmCheckSupport.ensureNotCancelled(ctx);
        Map<String, Object> vars = buildVars(input, requirements);
        String styleSuffix = officeStyleguideService.renderCheckSuffix(input.officeId());
        LlmResult<RequirementsCoverageLlmOutput> result = llmCheckSupport.callStructured(
                ctx, PROMPT_CODE, vars, RequirementsCoverageLlmOutput.class, SCHEMA_BASE_NAME, styleSuffix);

        Map<String, TextBlock> byId = LlmFindingDraftSupport.indexBlocks(input.blocks());
        DropCounter drops = new DropCounter();
        List<FindingDraft> findings = new ArrayList<>();
        List<Map<String, Object>> reportItems = new ArrayList<>();
        int met = 0;
        int partly = 0;
        int notMet = 0;

        List<RequirementsCoverageItem> rawItems =
                result.value() == null || result.value().items() == null
                        ? List.of()
                        : result.value().items();
        for (RequirementsCoverageItem item : rawItems) {
            String requirement = item.requirement();
            if (requirement == null || requirement.isBlank()) {
                drops.drop();
                continue;
            }
            String verdict = normalizeVerdict(item.verdict());
            if (verdict == null) {
                drops.drop();
                continue;
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("requirement", requirement);
            row.put("verdict", verdict);
            row.put("evidenceQuotes", evidenceQuotesToMaps(item.evidenceQuotes()));
            String comment = item.comment();
            if (comment != null && !comment.isBlank()) {
                row.put("comment", comment);
            }
            reportItems.add(row);

            switch (verdict) {
                case "met" -> met++;
                case "partly" -> {
                    partly++;
                    findings.add(toFinding(requirement, verdict, comment, item.evidenceQuotes(), byId, drops));
                }
                case "not_met" -> {
                    notMet++;
                    findings.add(toFinding(requirement, verdict, comment, item.evidenceQuotes(), byId, drops));
                }
                default -> { // guarded above
                }
            }
        }

        int total = reportItems.size();
        long ms = Math.max(0, (System.nanoTime() - started) / 1_000_000L);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("items", reportItems);
        report.put("total", total);
        report.put("met", met);
        report.put("partly", partly);
        report.put("notMet", notMet);

        Map<String, Number> metrics = new LinkedHashMap<>();
        metrics.put("llmCalls", 1);
        metrics.put("items", total);
        metrics.put("findings", findings.size());
        metrics.put("ms", ms);
        drops.mergeInto(metrics);

        return new BlockResult(findings, report, metrics);
    }

    private Map<String, Object> buildVars(CheckInput input, String requirements) throws CheckBlockException {
        try {
            List<Map<String, String>> payload = new ArrayList<>();
            for (TextBlock block : input.blocks()) {
                Map<String, String> row = new LinkedHashMap<>();
                row.put("blockId", block.blockId());
                String text = block.text();
                row.put("text", text == null ? "" : text);
                payload.add(row);
            }
            String textJson = objectMapper.writeValueAsString(payload);
            Map<String, Object> vars = new LinkedHashMap<>();
            vars.put("requirements", requirements.trim());
            vars.put("text", textJson);
            return vars;
        } catch (JacksonException e) {
            throw new CheckBlockException("Failed to serialize document blocks for LLM", e);
        }
    }

    private static boolean hasArticleText(List<TextBlock> blocks) {
        for (TextBlock block : blocks) {
            String text = block.text();
            if (text != null && !text.isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeVerdict(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "met", "partly", "not_met" -> raw.trim().toLowerCase(Locale.ROOT);
            default -> null;
        };
    }

    private static List<Map<String, Object>> evidenceQuotesToMaps(List<RequirementsEvidenceQuote> quotes) {
        if (quotes == null || quotes.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>(quotes.size());
        for (RequirementsEvidenceQuote q : quotes) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("blockId", q.blockId());
            map.put("quote", q.quote());
            out.add(map);
        }
        return out;
    }

    private static FindingDraft toFinding(
            String requirement,
            String verdict,
            String comment,
            List<RequirementsEvidenceQuote> evidenceQuotes,
            Map<String, TextBlock> byId,
            DropCounter drops) {
        List<AnchorDraft> anchors = new ArrayList<>();
        List<RequirementsEvidenceQuote> quotes =
                evidenceQuotes == null ? List.of() : evidenceQuotes;
        for (RequirementsEvidenceQuote eq : quotes) {
            LlmFindingDraftSupport.tryQuoteAnchor(eq.blockId(), eq.quote(), byId, drops)
                    .ifPresent(anchors::add);
        }
        boolean partlyVerdict = "partly".equals(verdict);
        String title = partlyVerdict ? TITLE_PARTLY : TITLE_NOT_MET;
        String explanation =
                (comment != null && !comment.isBlank())
                        ? comment
                        : (partlyVerdict ? DEFAULT_EXPL_PARTLY : DEFAULT_EXPL_NOT_MET);
        return new FindingDraft(
                FindingType.REQUIREMENT,
                FindingSeverity.MANDATORY,
                title,
                explanation,
                anchors,
                null,
                false,
                LlmFingerprint.build(DESCRIPTOR.id(), "requirement", requirement),
                null,
                requirement,
                List.of());
    }
}