// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.error.OperationNotImplementedException;
import com.digitilius.editoriallab.api.service.ModelConnectionApiService;
import com.digitilius.editoriallab.api.generated.api.OfficeApi;
import com.digitilius.editoriallab.api.generated.model.Dictionary;
import com.digitilius.editoriallab.api.generated.model.DictionaryEntry;
import com.digitilius.editoriallab.api.generated.model.EditorialMemory;
import com.digitilius.editoriallab.api.generated.model.ModelConnection;
import com.digitilius.editoriallab.api.generated.model.ModelConnectionPut;
import com.digitilius.editoriallab.api.generated.model.OfficeSettings;
import com.digitilius.editoriallab.api.generated.model.UsageSummary;
import com.digitilius.editoriallab.api.service.DictionaryApiService;
import com.digitilius.editoriallab.api.service.GlossaryDecisionsApiService;
import com.digitilius.editoriallab.api.service.MemoryApiService;
import com.digitilius.editoriallab.api.service.PublicationTargetsApiService;
import com.digitilius.editoriallab.api.generated.model.PublicationTarget;
import com.digitilius.editoriallab.api.generated.model.PublicationTargetCreate;
import com.digitilius.editoriallab.api.generated.model.GlossaryDecision;
import com.digitilius.editoriallab.api.generated.model.GlossaryDecisionCreate;
import com.digitilius.editoriallab.api.generated.model.OfficeWorkMode;
import com.digitilius.editoriallab.api.generated.model.OfficeWorkModePatch;
import com.digitilius.editoriallab.api.service.OfficeSettingsApiService;
import com.digitilius.editoriallab.api.service.OfficeWorkModeApiService;
import com.digitilius.editoriallab.security.CurrentUserService;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class OfficeController implements OfficeApi {

    private final CurrentUserService currentUserService;
    private final OfficeSettingsApiService officeSettingsApiService;
    private final DictionaryApiService dictionaryApiService;
    private final MemoryApiService memoryApiService;
    private final ModelConnectionApiService modelConnectionApiService;
    private final GlossaryDecisionsApiService glossaryDecisionsApiService;
    private final PublicationTargetsApiService publicationTargetsApiService;
    private final OfficeWorkModeApiService officeWorkModeApiService;

    public OfficeController(CurrentUserService currentUserService,
                            OfficeSettingsApiService officeSettingsApiService,
                            DictionaryApiService dictionaryApiService,
                            MemoryApiService memoryApiService,
                            ModelConnectionApiService modelConnectionApiService,
                            GlossaryDecisionsApiService glossaryDecisionsApiService,
                            PublicationTargetsApiService publicationTargetsApiService,
                            OfficeWorkModeApiService officeWorkModeApiService) {
        this.currentUserService = currentUserService;
        this.officeSettingsApiService = officeSettingsApiService;
        this.dictionaryApiService = dictionaryApiService;
        this.memoryApiService = memoryApiService;
        this.modelConnectionApiService = modelConnectionApiService;
        this.glossaryDecisionsApiService = glossaryDecisionsApiService;
        this.publicationTargetsApiService = publicationTargetsApiService;
        this.officeWorkModeApiService = officeWorkModeApiService;
    }

    @Override
    public Dictionary createDictionary(UUID id, Dictionary dictionary) {
        return dictionaryApiService.createDictionary(currentUserService.requireUserId(), id, dictionary);
    }

    @Override
    public DictionaryEntry createEntry(UUID id, UUID d, DictionaryEntry dictionaryEntry) {
        return dictionaryApiService.createEntry(currentUserService.requireUserId(), id, d, dictionaryEntry);
    }

    @Override
    public void deleteDictionary(UUID id, UUID d) {
        dictionaryApiService.deleteDictionary(currentUserService.requireUserId(), id, d);
    }

    @Override
    public void deleteEntry(UUID id, UUID d, UUID e) {
        dictionaryApiService.deleteEntry(currentUserService.requireUserId(), id, d, e);
    }

    @Override
    public void deleteMemory(UUID id, UUID m) {
        memoryApiService.deleteMemory(currentUserService.requireUserId(), id, m);
    }

    @Override
    public ModelConnection getModelConnection(UUID id) {
        return modelConnectionApiService.getModelConnection(currentUserService.requireUserId(), id);
    }

    @Override
    public OfficeSettings getSettings(UUID id) {
        return officeSettingsApiService.getSettings(currentUserService.requireUserId(), id);
    }

    @Override
    public UsageSummary getUsage(UUID id, @Nullable String month) {
        throw new OperationNotImplementedException("getUsage");
    }

    @Override
    public List<Dictionary> listDictionaries(UUID id) {
        return dictionaryApiService.listDictionaries(currentUserService.requireUserId(), id);
    }

    @Override
    public List<DictionaryEntry> listEntries(UUID id, UUID d, @Nullable String q) {
        return dictionaryApiService.listEntries(currentUserService.requireUserId(), id, d, q);
    }

    @Override
    public List<EditorialMemory> listMemory(UUID id) {
        return memoryApiService.listMemory(currentUserService.requireUserId(), id);
    }

    @Override
    public Dictionary patchDictionary(UUID id, UUID d, Dictionary dictionary) {
        return dictionaryApiService.patchDictionary(currentUserService.requireUserId(), id, d, dictionary);
    }

    @Override
    public DictionaryEntry patchEntry(UUID id, UUID d, UUID e, DictionaryEntry dictionaryEntry) {
        return dictionaryApiService.patchEntry(currentUserService.requireUserId(), id, d, e, dictionaryEntry);
    }

    @Override
    public ModelConnection putModelConnection(UUID id, ModelConnectionPut modelConnectionPut) {
        return modelConnectionApiService.putModelConnection(
                currentUserService.requireUserId(), id, modelConnectionPut);
    }

    @Override
    public OfficeSettings putSettings(UUID id, OfficeSettings officeSettings) {
        return officeSettingsApiService.putSettings(currentUserService.requireUserId(), id, officeSettings);
    }

    @Override
    public OfficeWorkMode patchOfficeWorkMode(UUID id, OfficeWorkModePatch officeWorkModePatch) {
        return officeWorkModeApiService.patchWorkMode(
                currentUserService.requireUserId(), id, officeWorkModePatch);
    }

    @Override
    public List<GlossaryDecision> listGlossaryDecisions(UUID id, @Nullable UUID entryId, @Nullable UUID articleId) {
        return glossaryDecisionsApiService.list(currentUserService.requireUserId(), id, entryId, articleId);
    }

    @Override
    public GlossaryDecision createGlossaryDecision(UUID id, GlossaryDecisionCreate glossaryDecisionCreate) {
        return glossaryDecisionsApiService.create(currentUserService.requireUserId(), id, glossaryDecisionCreate);
    }

    @Override
    public List<PublicationTarget> listPublicationTargets(UUID id) {
        return publicationTargetsApiService.list(currentUserService.requireUserId(), id);
    }

    @Override
    public PublicationTarget createPublicationTarget(UUID id, PublicationTargetCreate publicationTargetCreate) {
        return publicationTargetsApiService.create(currentUserService.requireUserId(), id, publicationTargetCreate);
    }
}
