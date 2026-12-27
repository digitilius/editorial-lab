// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.api.generated.model.ReleaseGate;
import org.openapitools.jackson.nullable.JsonNullable;
import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.guard.Blocker;
import com.digitilius.editoriallab.process.guard.BlockerKind;
import com.digitilius.editoriallab.process.guard.FindingGuard;
import com.digitilius.editoriallab.process.guard.GuardedTransition;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_ReleaseGateService")
public class ReleaseGateService {

    private final ArticlePublicationService publicationService;
    private final ReleaseGateChecklistBuilder checklistBuilder;
    private final ReleaseGatePreviewBuilder previewBuilder;
    private final FindingGuard findingGuard;
    private final ArticleApiMapper articleApiMapper;
    private final DataManager dataManager;

    public ReleaseGateService(
            ArticlePublicationService publicationService,
            ReleaseGateChecklistBuilder checklistBuilder,
            ReleaseGatePreviewBuilder previewBuilder,
            FindingGuard findingGuard,
            ArticleApiMapper articleApiMapper,
            DataManager dataManager) {
        this.publicationService = publicationService;
        this.checklistBuilder = checklistBuilder;
        this.previewBuilder = previewBuilder;
        this.findingGuard = findingGuard;
        this.articleApiMapper = articleApiMapper;
        this.dataManager = dataManager;
    }

    @Transactional(readOnly = true)
    public ReleaseGate build(Article article) {
        com.digitilius.editoriallab.api.generated.model.ArticlePublication publication =
                publicationService.getRepresentation(article);
        int mandatoryCount = countMandatoryOpenFindings(article.getId());
        ProofreadInfo proofread = loadLatestProofread(article.getId());
        TextVersion version = article.getCurrentVersion();

        ReleaseGate gate = new ReleaseGate();
        gate.setArticleId(article.getId());
        gate.setTitle(article.getTitle());
        gate.setTextVersionNumber(version != null ? version.getNumber() : 0);
        gate.setProofreadCompletedAt(proofread == null
                ? JsonNullable.of(null)
                : JsonNullable.of(proofread.closedAt()));
        gate.setProofreadEditor(proofread == null
                ? JsonNullable.of(null)
                : JsonNullable.of(articleApiMapper.toMemberRef(proofread.editor())));
        gate.setPublication(publication);
        gate.setChecklist(checklistBuilder.build(article, publication, mandatoryCount));
        gate.setPreview(previewBuilder.build(article, publication, version, proofread == null
                ? null
                : proofread.editor()));
        gate.setMandatoryOpenFindingsCount(mandatoryCount);
        return gate;
    }

    private int countMandatoryOpenFindings(UUID articleId) {
        List<Blocker> blockers = findingGuard.evaluate(articleId, GuardedTransition.RELEASE_APPROVE).blockers();
        return (int) blockers.stream().filter(blocker -> blocker.kind() == BlockerKind.FINDING).count();
    }

    @Nullable
    private ProofreadInfo loadLatestProofread(UUID articleId) {
        List<WorkAction> done = dataManager.load(WorkAction.class)
                .query("""
                        select w from editlab_WorkAction w
                        where w.subjectType = :subjectType
                        and w.subjectId = :subjectId
                        and w.actionType = :actionType
                        and w.status = :status
                        order by w.closedAt desc
                        """)
                .parameter("subjectType", WorkSubjectType.ARTICLE.getId())
                .parameter("subjectId", articleId)
                .parameter("actionType", WorkActionType.PROOFREAD.getId())
                .parameter("status", WorkActionStatus.DONE.getId())
                .maxResults(1)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("membership", m -> m.addFetchPlan(FetchPlan.INSTANCE_NAME).add("user")))
                .list();
        if (done.isEmpty()) {
            return null;
        }
        WorkAction action = done.getFirst();
        return new ProofreadInfo(action.getClosedAt(), action.getMembership());
    }

    private record ProofreadInfo(java.time.OffsetDateTime closedAt, @Nullable Membership editor) {}
}