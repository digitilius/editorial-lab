// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.Dictionary;
import com.digitilius.editoriallab.api.generated.model.DictionaryEntry;
import com.digitilius.editoriallab.api.generated.model.DictionaryKind;
import com.digitilius.editoriallab.api.generated.model.FindingSeverity;
import com.digitilius.editoriallab.process.GlossaryTermApprovalCoordinator;
import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.service.EventLog;
import io.jmix.core.DataManager;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service("editlab_DictionaryApiService")
public class DictionaryApiService {

    private final DataManager dataManager;
    private final OfficeAccessService officeAccessService;
    private final EventLog eventLog;
    private final GlossaryDecisionsApiService glossaryDecisionsApiService;
    private final GlossaryTermApprovalCoordinator glossaryTermApprovalCoordinator;

    public DictionaryApiService(DataManager dataManager,
                                OfficeAccessService officeAccessService,
                                EventLog eventLog,
                                GlossaryDecisionsApiService glossaryDecisionsApiService,
                                GlossaryTermApprovalCoordinator glossaryTermApprovalCoordinator) {
        this.dataManager = dataManager;
        this.officeAccessService = officeAccessService;
        this.eventLog = eventLog;
        this.glossaryDecisionsApiService = glossaryDecisionsApiService;
        this.glossaryTermApprovalCoordinator = glossaryTermApprovalCoordinator;
    }

    @Transactional(readOnly = true)
    public List<Dictionary> listDictionaries(UUID userId, UUID officeId) {
        officeAccessService.requireActiveMembership(userId, officeId);
        return dataManager.load(com.digitilius.editoriallab.entity.Dictionary.class)
                .query("select d from editlab_Dictionary d where d.office.id = :officeId order by d.name")
                .parameter("officeId", officeId)
                .list()
                .stream()
                .map(this::toDictionary)
                .toList();
    }

    @Transactional
    public Dictionary createDictionary(UUID userId, UUID officeId, Dictionary body) {
        officeAccessService.requireEditor(userId, officeId);
        validateDictionaryBody(body, true);

        EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();
        com.digitilius.editoriallab.entity.Dictionary dictionary =
                dataManager.create(com.digitilius.editoriallab.entity.Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(toEntityKind(body.getKind()));
        dictionary.setName(body.getName());
        dictionary.setIsDefault(false);
        dictionary = dataManager.save(dictionary);
        appendDictionaryChangedEvent(dictionary.getOffice(), dictionary.getId(), "created", null);
        return toDictionary(dictionary);
    }

    @Transactional
    public Dictionary patchDictionary(UUID userId, UUID officeId, UUID dictionaryId, Dictionary body) {
        officeAccessService.requireEditor(userId, officeId);
        com.digitilius.editoriallab.entity.Dictionary dictionary = requireDictionaryInOffice(dictionaryId, officeId);
        if (body.getKind() != null) {
            dictionary.setKind(toEntityKind(body.getKind()));
        }
        if (body.getName() != null) {
            dictionary.setName(body.getName());
        }
        dictionary = dataManager.save(dictionary);
        appendDictionaryChangedEvent(dictionary.getOffice(), dictionary.getId(), "updated", null);
        return toDictionary(dictionary);
    }

    @Transactional
    public void deleteDictionary(UUID userId, UUID officeId, UUID dictionaryId) {
        officeAccessService.requireEditor(userId, officeId);
        com.digitilius.editoriallab.entity.Dictionary dictionary = requireDictionaryInOffice(dictionaryId, officeId);
        EditorialOffice office = dictionary.getOffice();
        UUID id = dictionary.getId();
        dataManager.remove(dictionary);
        appendDictionaryChangedEvent(office, id, "deleted", null);
    }

    @Transactional(readOnly = true)
    public List<DictionaryEntry> listEntries(UUID userId, UUID officeId, UUID dictionaryId,
                                             @Nullable String query) {
        officeAccessService.requireActiveMembership(userId, officeId);
        requireDictionaryInOffice(dictionaryId, officeId);

        var loadContext = dataManager.load(com.digitilius.editoriallab.entity.DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e "
                        + "where e.dictionary.id = :dictionaryId "
                        + (hasQuery(query) ? "and lower(e.term) like lower(:query) " : "")
                        + "order by e.term")
                .parameter("dictionaryId", dictionaryId);
        if (hasQuery(query)) {
            loadContext.parameter("query", "%" + query.trim() + "%");
        }
        return loadContext.list().stream().map(this::toEntry).toList();
    }

    @Transactional
    public DictionaryEntry createEntry(UUID userId, UUID officeId, UUID dictionaryId, DictionaryEntry body) {
        officeAccessService.requireEditor(userId, officeId);
        com.digitilius.editoriallab.entity.Dictionary dictionary = requireDictionaryInOffice(dictionaryId, officeId);
        validateEntryBody(body, true);

        com.digitilius.editoriallab.entity.DictionaryEntry entry =
                dataManager.create(com.digitilius.editoriallab.entity.DictionaryEntry.class);
        entry.setDictionary(dictionary);
        entry.setOffice(dictionary.getOffice());
        applyEntryBody(entry, body);
        entry = dataManager.save(entry);
        appendDictionaryChangedEvent(dictionary.getOffice(), dictionary.getId(), "created", entry.getId());
        if (entry.getStatus() == com.digitilius.editoriallab.entity.DictionaryEntryStatus.PENDING_REVIEW) {
            glossaryTermApprovalCoordinator.afterEntrySaved(entry.getId());
        }
        return toEntry(entry);
    }

    @Transactional
    public DictionaryEntry patchEntry(UUID userId, UUID officeId, UUID dictionaryId, UUID entryId,
                                      DictionaryEntry body) {
        officeAccessService.requireEditor(userId, officeId);
        com.digitilius.editoriallab.entity.Dictionary dictionary = requireDictionaryInOffice(dictionaryId, officeId);
        com.digitilius.editoriallab.entity.DictionaryEntry entry =
                requireEntryInDictionary(entryId, dictionaryId, officeId);
        com.digitilius.editoriallab.entity.DictionaryEntryStatus previousStatus = entry.getStatus();
        com.digitilius.editoriallab.entity.DictionaryEntryStatus requestedStatus = body.getStatus() == null
                ? null
                : com.digitilius.editoriallab.entity.DictionaryEntryStatus.fromId(body.getStatus().getValue());
        glossaryDecisionsApiService.refuseStatusBypassIfBpmnActive(officeId, previousStatus, requestedStatus);
        applyEntryBody(entry, body);
        entry.setOffice(dictionary.getOffice());
        entry = dataManager.save(entry);
        if (entry.getStatus() == com.digitilius.editoriallab.entity.DictionaryEntryStatus.PENDING_REVIEW
                && previousStatus != com.digitilius.editoriallab.entity.DictionaryEntryStatus.PENDING_REVIEW) {
            glossaryTermApprovalCoordinator.afterEntrySaved(entry.getId());
        }
        appendDictionaryChangedEvent(dictionary.getOffice(), dictionary.getId(), "updated", entry.getId());
        return toEntry(entry);
    }

    @Transactional
    public void deleteEntry(UUID userId, UUID officeId, UUID dictionaryId, UUID entryId) {
        officeAccessService.requireEditor(userId, officeId);
        com.digitilius.editoriallab.entity.Dictionary dictionary = requireDictionaryInOffice(dictionaryId, officeId);
        com.digitilius.editoriallab.entity.DictionaryEntry entry =
                requireEntryInDictionary(entryId, dictionaryId, officeId);
        UUID removedEntryId = entry.getId();
        dataManager.remove(entry);
        appendDictionaryChangedEvent(dictionary.getOffice(), dictionary.getId(), "deleted", removedEntryId);
    }

    private com.digitilius.editoriallab.entity.Dictionary requireDictionaryInOffice(UUID dictionaryId,
                                                                                     UUID officeId) {
        com.digitilius.editoriallab.entity.Dictionary dictionary =
                dataManager.load(com.digitilius.editoriallab.entity.Dictionary.class).id(dictionaryId).optional()
                        .orElseThrow(() -> notFound("Dictionary not found"));
        if (dictionary.getOffice() == null || !officeId.equals(dictionary.getOffice().getId())) {
            throw notFound("Dictionary not found");
        }
        return dictionary;
    }

    private com.digitilius.editoriallab.entity.DictionaryEntry requireEntryInDictionary(UUID entryId,
                                                                                         UUID dictionaryId,
                                                                                         UUID officeId) {
        com.digitilius.editoriallab.entity.DictionaryEntry entry =
                dataManager.load(com.digitilius.editoriallab.entity.DictionaryEntry.class).id(entryId).optional()
                        .orElseThrow(() -> notFound("Dictionary entry not found"));
        if (entry.getDictionary() == null || !dictionaryId.equals(entry.getDictionary().getId())) {
            throw notFound("Dictionary entry not found");
        }
        if (entry.getOffice() == null || !officeId.equals(entry.getOffice().getId())) {
            throw notFound("Dictionary entry not found");
        }
        return entry;
    }

    private void validateDictionaryBody(Dictionary body, boolean create) {
        if (body.getKind() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "kind is required");
        }
        if (toEntityKind(body.getKind()) == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "kind is required");
        }
        if (create && (body.getName() == null || body.getName().isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "name is required");
        }
    }

    private void validateEntryBody(DictionaryEntry body, boolean create) {
        if (create && (body.getTerm() == null || body.getTerm().isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "term is required");
        }
    }

    private void applyEntryBody(com.digitilius.editoriallab.entity.DictionaryEntry entry, DictionaryEntry body) {
        if (body.getTerm() != null) {
            entry.setTerm(body.getTerm());
        }
        if (body.getVariants() != null) {
            entry.setVariants(ApiMapperSupport.serializeVariants(body.getVariants()));
        }
        if (body.getPreferred() != null) {
            entry.setPreferred(body.getPreferred());
        }
        if (body.getRule() != null) {
            entry.setRule(body.getRule());
        }
        if (body.getSeverity() != null) {
            try {
                entry.setSeverity(ApiMapperSupport.severityFromApi(body.getSeverity().getValue()));
            } catch (IllegalArgumentException exception) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, exception.getMessage());
            }
        }
        if (body.getStatus() != null) {
            entry.setStatus(com.digitilius.editoriallab.entity.DictionaryEntryStatus.fromId(body.getStatus().getValue()));
        }
    }

    private Dictionary toDictionary(com.digitilius.editoriallab.entity.Dictionary dictionary) {
        Dictionary model = new Dictionary();
        model.setId(dictionary.getId());
        com.digitilius.editoriallab.entity.DictionaryKind kind = dictionary.getKind();
        if (kind != null) {
            model.setKind(DictionaryKind.fromValue(kind.getId()));
        }
        model.setName(dictionary.getName());
        model.setIsDefault(dictionary.getIsDefault());
        return model;
    }

    private DictionaryEntry toEntry(com.digitilius.editoriallab.entity.DictionaryEntry entry) {
        DictionaryEntry model = new DictionaryEntry(entry.getTerm());
        model.setId(entry.getId());
        model.setVariants(ApiMapperSupport.parseVariants(entry.getVariants()));
        model.setPreferred(entry.getPreferred());
        model.setRule(entry.getRule());
        String severity = ApiMapperSupport.severityToApi(entry.getSeverity());
        if (severity != null) {
            model.setSeverity(FindingSeverity.fromValue(severity));
        }
        model.setStatus(com.digitilius.editoriallab.api.generated.model.DictionaryEntryStatus.fromValue(
                entry.getStatus().getId()));
        return model;
    }

    private static com.digitilius.editoriallab.entity.DictionaryKind toEntityKind(DictionaryKind kind) {
        if (kind == null) {
            return null;
        }
        return com.digitilius.editoriallab.entity.DictionaryKind.fromId(kind.getValue());
    }

    private static boolean hasQuery(@Nullable String query) {
        return query != null && !query.isBlank();
    }

    private static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, message);
    }

    private void appendDictionaryChangedEvent(EditorialOffice office,
                                              UUID dictionaryId,
                                              String action,
                                              @Nullable UUID entryId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", action);
        if (entryId != null) {
            payload.put("entryId", entryId);
        }
        eventLog.append(
                EventType.DICTIONARY_CHANGED,
                office,
                null,
                eventLog.resolveActor(office.getId()),
                "Dictionary",
                dictionaryId,
                payload);
    }
}