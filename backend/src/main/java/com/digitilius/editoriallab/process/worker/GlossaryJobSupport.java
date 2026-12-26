// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.process.GlossaryTermApprovalProcess;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component("editlab_GlossaryJobSupport")
public class GlossaryJobSupport {

    private final DataManager dataManager;

    public GlossaryJobSupport(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    public UUID resolveEntryId(ExternalJobContext context) throws ExternalJobPermanentFailureException {
        Map<String, Object> variables = context.variables();
        Object raw = variables.get(GlossaryTermApprovalProcess.VAR_ENTRY_ID);
        if (raw != null) {
            String text = raw.toString().strip();
            if (!text.isEmpty()) {
                try {
                    return UUID.fromString(text);
                } catch (IllegalArgumentException exception) {
                    throw new ExternalJobPermanentFailureException("Invalid entryId: " + text, exception);
                }
            }
        }
        throw new ExternalJobPermanentFailureException(
                "External job " + context.jobId() + " has no entryId variable");
    }

    public DictionaryEntry loadEntryForOffice(UUID entryId, UUID officeId) throws ExternalJobPermanentFailureException {
        DictionaryEntry entry = dataManager.load(DictionaryEntry.class)
                .id(entryId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.INSTANCE_NAME))
                .optional()
                .orElse(null);
        if (entry == null) {
            throw new ExternalJobPermanentFailureException("Dictionary entry not found: " + entryId);
        }
        if (entry.getOffice() == null || !officeId.equals(entry.getOffice().getId())) {
            throw new ExternalJobPermanentFailureException(
                    "Dictionary entry " + entryId + " does not belong to office " + officeId);
        }
        return entry;
    }
}