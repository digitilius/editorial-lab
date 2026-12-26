// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.DictionaryEntry;
import com.digitilius.editoriallab.api.generated.model.DictionaryEntryStatus;
import com.digitilius.editoriallab.api.generated.model.FindingSeverity;
import com.digitilius.editoriallab.api.generated.model.GlossaryEntryDetail;
import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.process.GlossaryEntryActionService;
import com.digitilius.editoriallab.process.GlossaryTermApprovalProcessStarter;
import com.digitilius.editoriallab.service.MembershipService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_GlossaryEntryApiService")
public class GlossaryEntryApiService {

    private final DataManager dataManager;
    private final MembershipService membershipService;
    private final GlossaryEntryActionService glossaryEntryActionService;
    private final GlossaryTermApprovalProcessStarter processStarter;

    public GlossaryEntryApiService(DataManager dataManager,
                                   MembershipService membershipService,
                                   GlossaryEntryActionService glossaryEntryActionService,
                                   GlossaryTermApprovalProcessStarter processStarter) {
        this.dataManager = dataManager;
        this.membershipService = membershipService;
        this.glossaryEntryActionService = glossaryEntryActionService;
        this.processStarter = processStarter;
    }

    @Transactional(readOnly = true)
    public GlossaryEntryDetail getDetail(UUID userId, UUID entryId) {
        com.digitilius.editoriallab.entity.DictionaryEntry entity = dataManager
                .load(com.digitilius.editoriallab.entity.DictionaryEntry.class)
                .id(entryId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office").add("dictionary"))
                .optional()
                .orElseThrow(GlossaryEntryApiService::notFound);

        UUID officeId = entity.getOffice() == null ? null : entity.getOffice().getId();
        if (officeId == null || !membershipService.isActiveMember(userId, officeId)) {
            throw notFound();
        }

        GlossaryEntryDetail detail = new GlossaryEntryDetail();
        detail.setEntry(toEntry(entity));
        detail.setOfficeId(officeId);
        detail.setDictionaryId(entity.getDictionary().getId());
        detail.setActionPanel(glossaryEntryActionService.buildPanel(entity));

        boolean pending = entity.getStatus() == com.digitilius.editoriallab.entity.DictionaryEntryStatus.PENDING_REVIEW;
        boolean directAllowed = pending && !processStarter.hasActiveGlossaryProcess(officeId);
        detail.setDirectDecisionAllowed(directAllowed);

        return detail;
    }

    private static DictionaryEntry toEntry(com.digitilius.editoriallab.entity.DictionaryEntry entry) {
        DictionaryEntry model = new DictionaryEntry(entry.getTerm());
        model.setId(entry.getId());
        model.setVariants(ApiMapperSupport.parseVariants(entry.getVariants()));
        model.setPreferred(entry.getPreferred());
        model.setRule(entry.getRule());
        String severity = ApiMapperSupport.severityToApi(entry.getSeverity());
        if (severity != null) {
            model.setSeverity(FindingSeverity.fromValue(severity));
        }
        model.setStatus(DictionaryEntryStatus.fromValue(entry.getStatus().getId()));
        return model;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Dictionary entry not found");
    }
}