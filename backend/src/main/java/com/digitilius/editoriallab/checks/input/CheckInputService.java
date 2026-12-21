// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.checks.model.PlatformProfile;
import com.digitilius.editoriallab.checks.model.PromptVersionRef;
import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.llm.PromptNotApprovedException;
import com.digitilius.editoriallab.llm.PromptRegistry;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleProfile;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.TextVersion;
import io.jmix.core.DataManager;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_CheckInputService")
public class CheckInputService {

    private final DataManager dataManager;
    private final DocumentProcessor documentProcessor;
    private final OfficeRulesLoader officeRulesLoader;
    private final SourceDocTextProvider sourceDocTextProvider;
    private final PromptRegistry promptRegistry;

    public CheckInputService(
            DataManager dataManager,
            DocumentProcessor documentProcessor,
            OfficeRulesLoader officeRulesLoader,
            SourceDocTextProvider sourceDocTextProvider,
            PromptRegistry promptRegistry) {
        this.dataManager = dataManager;
        this.documentProcessor = documentProcessor;
        this.officeRulesLoader = officeRulesLoader;
        this.sourceDocTextProvider = sourceDocTextProvider;
        this.promptRegistry = promptRegistry;
    }

    @Transactional(readOnly = true)
    public CheckInput build(UUID checkRunId) {
        CheckRun run = dataManager.load(CheckRun.class).id(checkRunId).optional()
                .orElseThrow(() -> new IllegalArgumentException("CheckRun not found: " + checkRunId));
        return build(run);
    }

    @Transactional(readOnly = true)
    public CheckInput build(CheckRun run) {
        Article article = Objects.requireNonNull(run.getArticle(), "CheckRun.article");
        TextVersion textVersion = Objects.requireNonNull(run.getTextVersion(), "CheckRun.textVersion");
        EditorialOffice office = Objects.requireNonNull(run.getOffice(), "CheckRun.office");

        DocumentTextIndex index = indexTextVersion(textVersion);
        List<TextBlock> blocks = index.blocks().stream()
                .map(s -> new TextBlock(s.blockId(), s.type(), s.text()))
                .toList();

        Set<String> changedBlockIds =
                run.getScope() == RunScope.FULL ? Set.of() : ChangedBlockIdsParser.parse(run.getBlockIds());

        OfficeRules rules = officeRulesLoader.load(office.getId(), article.getId());
        PlatformProfile platform = platformFromArticle(article);

        List<SourceDocText> sources =
                sourceDocTextProvider.textsForArticle(article.getId(), textVersion.getId());

        return new CheckInput(
                run.getId(),
                article.getId(),
                office.getId(),
                textVersion.getId(),
                textVersion.getNumber(),
                blocks,
                changedBlockIds,
                index.plainText(),
                index.blockRanges(),
                rules,
                article.getRequirementsText(),
                sources,
                platform,
                Map.of());
    }

    /**
     * @return immutable map of code to ref when every code has an approved version; empty map if
     *     promptCodes empty; null if any code lacks approval
     */
    @Nullable
    public Map<String, PromptVersionRef> tryResolvePrompts(Set<String> promptCodes, UUID officeId) {
        if (promptCodes.isEmpty()) {
            return Map.of();
        }
        Map<String, PromptVersionRef> resolved = new LinkedHashMap<>();
        for (String code : promptCodes) {
            try {
                PromptVersion version = promptRegistry.approved(code, officeId);
                resolved.put(code, toPromptVersionRef(version));
            } catch (PromptNotApprovedException e) {
                return null;
            }
        }
        return Map.copyOf(resolved);
    }

    private static PromptVersionRef toPromptVersionRef(PromptVersion pv) {
        return new PromptVersionRef(
                pv.getId(),
                pv.getPrompt().getCode(),
                pv.getNumber(),
                pv.getModel());
    }

    public DocumentTextIndex indexTextVersion(TextVersion textVersion) {
        DocumentTextIndex index = documentProcessor.indexCommittedDocument(textVersion.getDocument());
        String storedPlain = textVersion.getPlainText();
        if (storedPlain != null && !index.plainText().equals(storedPlain)) {
            throw new IllegalStateException("plainText mismatch for text version " + textVersion.getId());
        }
        return index;
    }

    private static PlatformProfile platformFromArticle(Article article) {
        ArticleProfile profile = article.getProfile();
        if (profile == null) {
            return null;
        }
        return new PlatformProfile(profile.getId(), profile.getName());
    }
}