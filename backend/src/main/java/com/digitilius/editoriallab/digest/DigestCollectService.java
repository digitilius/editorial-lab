// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.OfficeFeedSource;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service("editlab_DigestCollectService")
public class DigestCollectService {

    private static final Logger log = LoggerFactory.getLogger(DigestCollectService.class);

    private static final int TITLE_MAX = 255;

    private final DataManager dataManager;
    private final DigestPeriodResolver periodResolver;
    private final DigestFeedCollector feedCollector;
    private final DigestItemEnricher itemEnricher;
    private final TransactionTemplate writeTransaction;

    public DigestCollectService(
            DataManager dataManager,
            DigestPeriodResolver periodResolver,
            DigestFeedCollector feedCollector,
            DigestItemEnricher itemEnricher,
            PlatformTransactionManager transactionManager) {
        this.dataManager = dataManager;
        this.periodResolver = periodResolver;
        this.feedCollector = feedCollector;
        this.itemEnricher = itemEnricher;
        this.writeTransaction = new TransactionTemplate(transactionManager);
        this.writeTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Collects feed items for a digest. Safe to retry when status is already {@link DigestStatus#SELECTION} or
     * {@link DigestStatus#COMPLETED}.
     */
    public CollectOutcome collect(UUID digestId, UUID officeId, UUID agentMembershipId) {
        Digest digest = dataManager.load(Digest.class)
                .id(digestId)
                .fetchPlan(fetchPlanBuilder -> fetchPlanBuilder
                        .addFetchPlan(FetchPlan.BASE)
                        .add("office", FetchPlan.INSTANCE_NAME))
                .optional()
                .orElse(null);
        if (digest == null) {
            return CollectOutcome.NOT_FOUND;
        }
        if (!Objects.equals(digest.getOffice().getId(), officeId)) {
            return CollectOutcome.OFFICE_MISMATCH;
        }
        DigestStatus status = digest.getStatus();
        if (status == DigestStatus.SELECTION || status == DigestStatus.COMPLETED) {
            return CollectOutcome.IDEMPOTENT;
        }
        if (status != DigestStatus.COLLECTING) {
            log.warn("Digest {} has unexpected status {} for collect", digestId, status);
            return CollectOutcome.IDEMPOTENT;
        }

        Set<String> existingUrls = loadExistingUrls(digestId);
        DigestPeriodResolver.EffectivePeriod period = periodResolver.resolve(digest);
        List<CollectedFeedItem> candidates = feedCollector.collect(
                digestId, officeId, period.periodStart(), period.periodEnd(), existingUrls);
        List<CollectedFeedItem> newItems = candidates.stream()
                .filter(item -> !existingUrls.contains(item.normalizedUrl()))
                .toList();

        List<DigestItemEnricher.EnrichedFeedItem> enriched =
                itemEnricher.enrich(digestId, officeId, agentMembershipId, period, newItems);

        writeTransaction.executeWithoutResult(statusTx -> persistCollected(digestId, period, enriched));
        return CollectOutcome.SUCCESS;
    }

    private void persistCollected(
            UUID digestId,
            DigestPeriodResolver.EffectivePeriod period,
            List<DigestItemEnricher.EnrichedFeedItem> enriched) {
        Digest digest = dataManager.load(Digest.class).id(digestId).one();
        DigestStatus status = digest.getStatus();
        if (status == DigestStatus.SELECTION || status == DigestStatus.COMPLETED) {
            return;
        }
        if (status != DigestStatus.COLLECTING) {
            return;
        }
        if (period.persistStart()) {
            digest.setPeriodStart(period.periodStart());
        }
        if (period.persistEnd()) {
            digest.setPeriodEnd(period.periodEnd());
        }
        SaveContext saveContext = new SaveContext();
        saveContext.saving(digest);
        for (DigestItemEnricher.EnrichedFeedItem row : enriched) {
            DigestItem entity = dataManager.create(DigestItem.class);
            entity.setDigest(digest);
            OfficeFeedSource feedSource = dataManager.getReference(OfficeFeedSource.class, row.item().feedSourceId());
            entity.setFeedSource(feedSource);
            entity.setTitle(resolveTitle(row));
            entity.setSourceUrl(row.item().normalizedUrl());
            entity.setPublishedAt(row.item().publishedAt());
            entity.setSummary(row.summary());
            entity.setRecommendation(row.recommendation());
            saveContext.saving(entity);
        }
        digest.setStatus(DigestStatus.SELECTION);
        dataManager.save(saveContext);
    }

    private static String resolveTitle(DigestItemEnricher.EnrichedFeedItem row) {
        String title = row.item().title();
        if (title == null || title.isBlank()) {
            title = row.item().normalizedUrl();
        }
        if (title == null || title.isBlank()) {
            title = row.item().sourceTitle() != null ? row.item().sourceTitle() : "Material";
        }
        return DigestSnippetSupport.truncate(title.strip(), TITLE_MAX);
    }

    private Set<String> loadExistingUrls(UUID digestId) {
        List<String> urls = dataManager.loadValue(
                        "select i.sourceUrl from editlab_DigestItem i where i.digest.id = :digestId and i.sourceUrl is not null",
                        String.class)
                .parameter("digestId", digestId)
                .list();
        return new HashSet<>(urls);
    }

    public enum CollectOutcome {
        SUCCESS,
        IDEMPOTENT,
        NOT_FOUND,
        OFFICE_MISMATCH
    }
}