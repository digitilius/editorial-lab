// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.Digest;
import com.digitilius.editoriallab.api.generated.model.DigestActionPanel;
import com.digitilius.editoriallab.api.generated.model.DigestItemsPatch;
import com.digitilius.editoriallab.api.generated.model.DigestItemsPatchItemsInner;
import com.digitilius.editoriallab.api.generated.model.DigestPanelAction;
import com.digitilius.editoriallab.api.generated.model.DigestStatus;
import com.digitilius.editoriallab.api.generated.model.DigestSummary;
import com.digitilius.editoriallab.api.generated.model.StartDigestRequest;
import com.digitilius.editoriallab.api.mapper.DigestApiMapper;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.TranslationMode;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.DigestActionService;
import com.digitilius.editoriallab.process.DigestLaunchOutcome;
import com.digitilius.editoriallab.process.DigestProcessStarter;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service("editlab_DigestsApiService")
public class DigestsApiService {

    private final DataManager dataManager;
    private final OfficeAccessService officeAccessService;
    private final DigestApiMapper digestApiMapper;
    private final DigestProcessStarter digestProcessStarter;
    private final DigestActionService digestActionService;

    public DigestsApiService(DataManager dataManager,
                             OfficeAccessService officeAccessService,
                             DigestApiMapper digestApiMapper,
                             DigestProcessStarter digestProcessStarter,
                             DigestActionService digestActionService) {
        this.dataManager = dataManager;
        this.officeAccessService = officeAccessService;
        this.digestApiMapper = digestApiMapper;
        this.digestProcessStarter = digestProcessStarter;
        this.digestActionService = digestActionService;
    }

    @Transactional(readOnly = true)
    public List<DigestSummary> listDigests(UUID userId, UUID officeId) {
        officeAccessService.requireActiveMembership(userId, officeId);
        List<com.digitilius.editoriallab.entity.Digest> rows = dataManager.load(com.digitilius.editoriallab.entity.Digest.class)
                .query("select d from editlab_Digest d where d.office.id = :officeId")
                .parameter("officeId", officeId)
                .sort(Sort.by(Sort.Direction.DESC, "createdDate", "id"))
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .list();
        return rows.stream().map(digestApiMapper::toSummary).toList();
    }

    @Transactional(readOnly = true)
    public Digest getDigest(UUID userId, UUID officeId, UUID digestId) {
        officeAccessService.requireActiveMembership(userId, officeId);
        com.digitilius.editoriallab.entity.Digest digest = loadDigestInOffice(officeId, digestId);
        List<DigestItem> items = loadItems(digestId);
        return digestApiMapper.toDigest(digest, items);
    }

    @Transactional
    public Digest patchDigestItems(UUID userId, UUID officeId, UUID digestId, DigestItemsPatch patch) {
        officeAccessService.requireEditor(userId, officeId);
        com.digitilius.editoriallab.entity.Digest digest = loadDigestInOffice(officeId, digestId);
        if (digest.getStatus() != com.digitilius.editoriallab.entity.DigestStatus.SELECTION) {
            throw conflict("Digest items can only be patched during selection");
        }

        List<DigestItem> existing = loadItems(digestId);
        Map<UUID, DigestItem> byId = new HashMap<>();
        for (DigestItem item : existing) {
            byId.put(item.getId(), item);
        }

        for (DigestItemsPatchItemsInner entry : patch.getItems()) {
            DigestItem item = byId.get(entry.getId());
            if (item == null) {
                throw validation("Unknown digest item id " + entry.getId());
            }
            if (entry.getSelected() != null) {
                item.setSelected(entry.getSelected());
            }
            if (entry.getTranslationMode() != null) {
                item.setTranslationMode(DigestApiMapper.toEntityTranslationMode(entry.getTranslationMode()));
            }
            if (entry.getAssistantNote() != null && entry.getAssistantNote().isPresent()) {
                item.setAssistantNote(entry.getAssistantNote().get());
            } else if (entry.getAssistantNote() != null && !entry.getAssistantNote().isPresent()) {
                item.setAssistantNote(null);
            }
            if (Boolean.TRUE.equals(item.getSelected()) && item.getTranslationMode() == null) {
                item.setTranslationMode(TranslationMode.FULL);
            }
        }
        dataManager.saveAll(existing);

        com.digitilius.editoriallab.entity.Digest reloaded = dataManager.load(com.digitilius.editoriallab.entity.Digest.class)
                .id(digestId)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .one();
        return digestApiMapper.toDigest(reloaded, loadItems(digestId));
    }

    @Transactional
    public DigestSummary startDigest(UUID userId, UUID officeId, @Nullable StartDigestRequest body) {
        officeAccessService.requireEditor(userId, officeId);
        String processKey = resolveProcessKey(officeId, body);
        DigestLaunchOutcome outcome;
        try {
            outcome = digestProcessStarter.startManual(officeId, processKey);
        } catch (IllegalArgumentException e) {
            throw unprocessable(e.getMessage());
        }
        return switch (outcome) {
            case DigestLaunchOutcome.Started started -> digestApiMapper.toSummary(
                    dataManager.load(com.digitilius.editoriallab.entity.Digest.class)
                            .id(started.digestId())
                            .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                            .one());
            case DigestLaunchOutcome.SkippedActiveDigest ignored ->
                    throw conflict("An active digest already exists for this office");
            case DigestLaunchOutcome.SkippedDuplicateSlot ignored ->
                    throw conflict("A digest for this scheduled slot already exists");
            case DigestLaunchOutcome.SkippedEngineDisabled ignored -> throw engineUnavailable();
            case DigestLaunchOutcome.FailedEngine ignored -> throw engineUnavailable();
        };
    }

    @Transactional
    public DigestActionPanel doDigestAction(UUID digestId, DigestPanelAction action, UUID userId) {
        if (action != DigestPanelAction.COMPLETE_SELECTION) {
            throw validation("Unsupported digest action " + action);
        }
        digestActionService.completeSelection(digestId, userId);
        DigestActionPanel panel = new DigestActionPanel();
        panel.setDigestId(digestId);
        panel.setStatus(DigestStatus.COMPLETED);
        panel.currentAction(null);
        panel.setButtons(new ArrayList<>());
        panel.setBlockers(new ArrayList<>());
        return panel;
    }

    private String resolveProcessKey(UUID officeId, @Nullable StartDigestRequest body) {
        String requested = body == null ? null : body.getProcessKey();
        if (requested != null && !requested.isBlank()) {
            String key = requested.trim();
            if (!isActiveDigestProcess(officeId, key)) {
                throw unprocessable("No active DIGEST OfficeProcess with process key " + key);
            }
            return key;
        }
        OfficeProcess officeProcess = findDefaultDigestProcess(officeId);
        if (officeProcess == null) {
            throw unprocessable("Office has no active DIGEST OfficeProcess");
        }
        return officeProcess.getProcessKey();
    }

    private boolean isActiveDigestProcess(UUID officeId, String processKey) {
        Long count = dataManager.loadValue(
                        "select count(op) from editlab_OfficeProcess op where op.office.id = :officeId "
                                + "and op.processKey = :key and op.subjectType = :subject and op.active = true",
                        Long.class)
                .parameter("officeId", officeId)
                .parameter("key", processKey)
                .parameter("subject", WorkSubjectType.DIGEST.getId())
                .one();
        return count != null && count > 0;
    }

    @Nullable
    private OfficeProcess findDefaultDigestProcess(UUID officeId) {
        List<OfficeProcess> rows = dataManager.load(OfficeProcess.class)
                .query("select op from editlab_OfficeProcess op where op.office.id = :officeId "
                        + "and op.subjectType = :subject and op.active = true order by op.isDefault desc, op.createdDate asc")
                .parameter("officeId", officeId)
                .parameter("subject", WorkSubjectType.DIGEST.getId())
                .fetchPlan(FetchPlan.BASE)
                .list();
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private com.digitilius.editoriallab.entity.Digest loadDigestInOffice(UUID officeId, UUID digestId) {
        com.digitilius.editoriallab.entity.Digest digest = dataManager.load(com.digitilius.editoriallab.entity.Digest.class)
                .id(digestId)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .optional()
                .orElseThrow(() -> notFound("Digest not found"));
        if (!digest.getOffice().getId().equals(officeId)) {
            throw notFound("Digest not found");
        }
        return digest;
    }

    private List<DigestItem> loadItems(UUID digestId) {
        return dataManager.load(DigestItem.class)
                .query("select i from editlab_DigestItem i where i.digest.id = :digestId")
                .parameter("digestId", digestId)
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE)
                        .add("createdArticle", FetchPlan.INSTANCE_NAME)
                        .add("digest", d -> d.add("office", FetchPlan.BASE)))
                .list();
    }

    private static ApiException notFound(String detail) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, detail);
    }

    private static ApiException validation(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, detail);
    }

    private static ApiException conflict(String detail) {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, detail);
    }

    private static ApiException unprocessable(String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCode.VALIDATION, detail);
    }

    private static ApiException engineUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.ENGINE_UNAVAILABLE,
                "The process engine is unavailable, try again later");
    }
}