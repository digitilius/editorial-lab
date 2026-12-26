// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.entity.OfficeFeedSource;
import io.jmix.core.DataManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Component("editlab_DigestFeedCollector")
public class DigestFeedCollector {

    static final int MAX_ITEMS_PER_DIGEST = 200;

    private static final Logger log = LoggerFactory.getLogger(DigestFeedCollector.class);

    private final DataManager dataManager;
    private final DigestFeedFetch digestFeedFetch;
    private final FeedParseService feedParseService;

    public DigestFeedCollector(
            DataManager dataManager, DigestFeedFetch digestFeedFetch, FeedParseService feedParseService) {
        this.dataManager = dataManager;
        this.digestFeedFetch = digestFeedFetch;
        this.feedParseService = feedParseService;
    }

    public List<CollectedFeedItem> collect(
            UUID digestId,
            UUID officeId,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            Set<String> existingNormalizedUrls) {
        List<OfficeFeedSource> sources = dataManager.load(OfficeFeedSource.class)
                .query(
                        "select s from editlab_OfficeFeedSource s "
                                + "where s.office.id = :officeId and (s.active = true or s.active is null) "
                                + "order by s.createdDate, s.id")
                .parameter("officeId", officeId)
                .list();

        Set<String> seen = new HashSet<>(existingNormalizedUrls);
        List<CollectedFeedItem> collected = new ArrayList<>();
        for (OfficeFeedSource source : sources) {
            if (collected.size() >= MAX_ITEMS_PER_DIGEST) {
                log.info("Digest {} reached item cap {}", digestId, MAX_ITEMS_PER_DIGEST);
                break;
            }
            try {
                List<CollectedFeedItem> fromSource = collectSource(digestId, source, periodStart, periodEnd, seen);
                for (CollectedFeedItem item : fromSource) {
                    if (collected.size() >= MAX_ITEMS_PER_DIGEST) {
                        break;
                    }
                    collected.add(item);
                }
            } catch (Exception exception) {
                log.warn(
                        "Digest {} feed source {} failed: {}",
                        digestId,
                        source.getId(),
                        exception.getMessage(),
                        exception);
            }
        }
        return collected;
    }

    private List<CollectedFeedItem> collectSource(
            UUID digestId,
            OfficeFeedSource source,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            Set<String> seen)
            throws Exception {
        var fetched = digestFeedFetch.fetch(source);
        if (fetched.isEmpty()) {
            log.warn("Digest {} feed source {} fetch failed", digestId, source.getId());
            return List.of();
        }
        var feed = fetched.get();
        List<RawFeedItem> parsed;
        try {
            parsed = feedParseService.parse(source.getKind(), feed.body(), feed.contentType(), feed.finalUri());
        } catch (Exception exception) {
            log.warn(
                    "Digest {} feed source {} parse failed: {}",
                    digestId,
                    source.getId(),
                    exception.getMessage());
            return List.of();
        }
        List<CollectedFeedItem> result = new ArrayList<>();
        for (RawFeedItem raw : parsed) {
            String normalized = DigestUrlNormalizer.normalizeForDedup(raw.sourceUrl(), feed.finalUri());
            if (normalized == null || !seen.add(normalized)) {
                continue;
            }
            if (!withinPeriod(raw.publishedAt(), periodStart, periodEnd)) {
                continue;
            }
            result.add(CollectedFeedItem.from(source, raw, normalized));
        }
        if (parsed.isEmpty()) {
            log.warn("Digest {} feed source {} produced no items after parse", digestId, source.getId());
        }
        return result;
    }

    static boolean withinPeriod(
            @Nullable OffsetDateTime publishedAt, OffsetDateTime periodStart, OffsetDateTime periodEnd) {
        if (publishedAt == null) {
            return true;
        }
        if (publishedAt.isAfter(periodEnd)) {
            return false;
        }
        return !publishedAt.isBefore(periodStart);
    }
}