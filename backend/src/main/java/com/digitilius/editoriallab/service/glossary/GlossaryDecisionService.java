// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.glossary;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.GlossaryDecision;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.service.EventLog;
import io.jmix.core.DataManager;
import io.jmix.core.TimeSource;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_GlossaryDecisionService")
public class GlossaryDecisionService {

    public static final String DECISION_APPROVE = "approve";
    public static final String DECISION_REJECT = "reject";

    private final DataManager dataManager;
    private final TimeSource timeSource;
    private final EventLog eventLog;

    public GlossaryDecisionService(DataManager dataManager, TimeSource timeSource, EventLog eventLog) {
        this.dataManager = dataManager;
        this.timeSource = timeSource;
        this.eventLog = eventLog;
    }

    public static void validateDecisionValue(String decision) {
        if (!DECISION_APPROVE.equals(decision) && !DECISION_REJECT.equals(decision)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION,
                    "decision must be approve or reject");
        }
    }

    @Transactional
    public GlossaryDecision applyDecision(
            DictionaryEntry entry,
            @Nullable Article article,
            String decision,
            @Nullable String rationale,
            @Nullable Membership decidedBy,
            @Nullable String sourceTaskId) {
        validateDecisionValue(decision);
        DictionaryEntryStatus newStatus = DECISION_APPROVE.equals(decision)
                ? DictionaryEntryStatus.APPROVED
                : DictionaryEntryStatus.ARCHIVED;
        DictionaryEntry managed = dataManager.load(DictionaryEntry.class)
                .id(entry.getId())
                .fetchPlan(fp -> fp.addFetchPlan(io.jmix.core.FetchPlan.BASE).add("office").add("dictionary"))
                .one();
        requirePendingReview(managed);
        managed.setStatus(newStatus);
        dataManager.save(managed);

        OffsetDateTime decidedAt = timeSource.now().toOffsetDateTime();
        GlossaryDecision row = dataManager.create(GlossaryDecision.class);
        row.setOffice(managed.getOffice());
        row.setEntry(managed);
        row.setArticle(article);
        row.setDecision(decision);
        row.setRationale(rationale);
        row.setDecidedBy(decidedBy);
        row.setDecidedAt(decidedAt);
        row.setSourceTaskId(sourceTaskId);
        GlossaryDecision saved = dataManager.save(row);
        appendDictionaryChangedEvent(managed.getOffice().getId(), managed.getDictionary().getId(), managed.getId());
        return saved;
    }

    /**
     * Applies approval from glossary.apply ({@code stApply}) when the entry is still pending.
     */
    @Transactional
    public void applyApprovedFromWorker(UUID entryId, UUID officeId, @Nullable String rationale,
                                         @Nullable UUID decidedByMembershipId, @Nullable String sourceTaskId) {
        DictionaryEntry entry = loadEntryForOffice(entryId, officeId);
        if (entry.getStatus() != DictionaryEntryStatus.PENDING_REVIEW) {
            return;
        }
        Membership decidedBy = decidedByMembershipId == null
                ? null
                : dataManager.load(Membership.class).id(decidedByMembershipId).optional().orElse(null);
        applyDecision(entry, null, DECISION_APPROVE, rationale, decidedBy, sourceTaskId);
    }

    public void requirePendingReview(DictionaryEntry entry) {
        if (entry.getStatus() != DictionaryEntryStatus.PENDING_REVIEW) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT,
                    "Decision applies only to entries in PENDING_REVIEW status");
        }
    }

    public DictionaryEntry loadEntryForOffice(UUID entryId, UUID officeId) {
        DictionaryEntry entry = dataManager.load(DictionaryEntry.class)
                .id(entryId)
                .fetchPlan(fp -> fp.addFetchPlan(io.jmix.core.FetchPlan.BASE).add("office").add("dictionary"))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND,
                        "Dictionary entry not found"));
        if (entry.getOffice() == null || !officeId.equals(entry.getOffice().getId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Dictionary entry not found");
        }
        return entry;
    }

    private void appendDictionaryChangedEvent(UUID officeId, UUID dictionaryId, UUID entryId) {
        EditorialOffice office = dataManager.getReference(EditorialOffice.class, officeId);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", "glossary_decision");
        payload.put("entryId", entryId);
        eventLog.append(
                EventType.DICTIONARY_CHANGED,
                office,
                null,
                eventLog.resolveActor(officeId),
                "Dictionary",
                dictionaryId,
                payload);
    }
}