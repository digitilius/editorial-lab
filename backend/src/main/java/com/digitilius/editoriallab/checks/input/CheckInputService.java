// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.checks.model.PlatformProfile;
import com.digitilius.editoriallab.checks.model.TextBlock;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.DocumentTextIndex;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleProfile;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.TextVersion;
import io.jmix.core.DataManager;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_CheckInputService")
public class CheckInputService {

    private final DataManager dataManager;
    private final DocumentProcessor documentProcessor;
    private final OfficeRulesLoader officeRulesLoader;

    public CheckInputService(
            DataManager dataManager,
            DocumentProcessor documentProcessor,
            OfficeRulesLoader officeRulesLoader) {
        this.dataManager = dataManager;
        this.documentProcessor = documentProcessor;
        this.officeRulesLoader = officeRulesLoader;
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
                List.of(),
                platform,
                Map.of());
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