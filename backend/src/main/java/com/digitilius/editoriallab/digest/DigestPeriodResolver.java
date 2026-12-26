// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestStatus;
import io.jmix.core.DataManager;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Resolves effective collection period boundaries for a digest. */
@Component("editlab_DigestPeriodResolver")
public class DigestPeriodResolver {

    private final DataManager dataManager;

    public DigestPeriodResolver(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    public EffectivePeriod resolve(Digest digest) {
        OffsetDateTime periodEnd = digest.getPeriodEnd() != null ? digest.getPeriodEnd() : OffsetDateTime.now();
        OffsetDateTime periodStart = digest.getPeriodStart();
        boolean persistStart = digest.getPeriodStart() == null;
        boolean persistEnd = digest.getPeriodEnd() == null;
        if (periodStart == null) {
            periodStart = previousCompletedPeriodEnd(digest, periodEnd);
            if (periodStart == null) {
                periodStart = periodEnd.minusDays(7);
            }
        }
        return new EffectivePeriod(periodStart, periodEnd, persistStart, persistEnd);
    }

    @Nullable
    private OffsetDateTime previousCompletedPeriodEnd(Digest digest, OffsetDateTime effectivePeriodEnd) {
        UUID officeId = digest.getOffice().getId();
        String processKey = digest.getProcessKey();
        return dataManager.loadValue(
                        "select d.periodEnd from editlab_Digest d "
                                + "where d.office.id = :officeId "
                                + "and d.processKey = :processKey "
                                + "and d.status = :status "
                                + "and d.periodEnd is not null "
                                + "and d.periodEnd <= :periodEnd "
                                + "order by d.periodEnd desc",
                        OffsetDateTime.class)
                .parameter("officeId", officeId)
                .parameter("processKey", processKey)
                .parameter("status", DigestStatus.COMPLETED.getId())
                .parameter("periodEnd", effectivePeriodEnd)
                .maxResults(1)
                .optional()
                .orElse(null);
    }

    public record EffectivePeriod(
            OffsetDateTime periodStart, OffsetDateTime periodEnd, boolean persistStart, boolean persistEnd) {}
}