// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.dto.DictionaryDto;
import com.digitilius.editoriallab.api.dto.DictionaryEntryDto;
import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.FindingSeverity;
import io.jmix.core.DataManager;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service("editlab_DictionaryApiService")
public class DictionaryApiService {

    private final DataManager dataManager;
    private final OfficeAccessService officeAccessService;

    public DictionaryApiService(DataManager dataManager, OfficeAccessService officeAccessService) {
        this.dataManager = dataManager;
        this.officeAccessService = officeAccessService;
    }

    @Transactional(readOnly = true)
    public List<DictionaryDto> listDictionaries(UUID userId, UUID officeId) {
        officeAccessService.requireActiveMembership(userId, officeId);
        return dataManager.load(Dictionary.class)
                .query("select d from editlab_Dictionary d where d.office.id = :officeId order by d.name")
                .parameter("officeId", officeId)
                .list()
                .stream()
                .map(this::toDictionaryDto)
                .toList();
    }

    @Transactional
    public DictionaryDto createDictionary(UUID userId, UUID officeId, DictionaryDto body) {
        officeAccessService.requireEditor(userId, officeId);
        validateDictionaryBody(body, true);

        EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();
        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(DictionaryKind.fromId(body.kind()));
        dictionary.setName(body.name());
        dictionary.setIsDefault(false);
        dictionary = dataManager.save(dictionary);
        return toDictionaryDto(dictionary);
    }

    @Transactional
    public DictionaryDto patchDictionary(UUID userId, UUID officeId, UUID dictionaryId, DictionaryDto body) {
        officeAccessService.requireEditor(userId, officeId);
        Dictionary dictionary = requireDictionaryInOffice(dictionaryId, officeId);
        if (body.kind() != null) {
            DictionaryKind kind = DictionaryKind.fromId(body.kind());
            if (kind == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "Unknown dictionary kind");
            }
            dictionary.setKind(kind);
        }
        if (body.name() != null) {
            dictionary.setName(body.name());
        }
        dictionary = dataManager.save(dictionary);
        return toDictionaryDto(dictionary);
    }

    @Transactional
    public void deleteDictionary(UUID userId, UUID officeId, UUID dictionaryId) {
        officeAccessService.requireEditor(userId, officeId);
        Dictionary dictionary = requireDictionaryInOffice(dictionaryId, officeId);
        dataManager.remove(dictionary);
    }

    @Transactional(readOnly = true)
    public List<DictionaryEntryDto> listEntries(UUID userId, UUID officeId, UUID dictionaryId,
                                                @Nullable String query) {
        officeAccessService.requireActiveMembership(userId, officeId);
        requireDictionaryInOffice(dictionaryId, officeId);

        var loadContext = dataManager.load(DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e "
                        + "where e.dictionary.id = :dictionaryId "
                        + (hasQuery(query) ? "and lower(e.term) like lower(:query) " : "")
                        + "order by e.term")
                .parameter("dictionaryId", dictionaryId);
        if (hasQuery(query)) {
            loadContext.parameter("query", "%" + query.trim() + "%");
        }
        return loadContext.list().stream().map(this::toEntryDto).toList();
    }

    @Transactional
    public DictionaryEntryDto createEntry(UUID userId, UUID officeId, UUID dictionaryId, DictionaryEntryDto body) {
        officeAccessService.requireEditor(userId, officeId);
        Dictionary dictionary = requireDictionaryInOffice(dictionaryId, officeId);
        validateEntryBody(body, true);

        DictionaryEntry entry = dataManager.create(DictionaryEntry.class);
        entry.setDictionary(dictionary);
        entry.setOffice(dictionary.getOffice());
        applyEntryBody(entry, body);
        entry = dataManager.save(entry);
        return toEntryDto(entry);
    }

    @Transactional
    public DictionaryEntryDto patchEntry(UUID userId, UUID officeId, UUID dictionaryId, UUID entryId,
                                         DictionaryEntryDto body) {
        officeAccessService.requireEditor(userId, officeId);
        Dictionary dictionary = requireDictionaryInOffice(dictionaryId, officeId);
        DictionaryEntry entry = requireEntryInDictionary(entryId, dictionaryId, officeId);
        applyEntryBody(entry, body);
        entry.setOffice(dictionary.getOffice());
        entry = dataManager.save(entry);
        return toEntryDto(entry);
    }

    @Transactional
    public void deleteEntry(UUID userId, UUID officeId, UUID dictionaryId, UUID entryId) {
        officeAccessService.requireEditor(userId, officeId);
        requireDictionaryInOffice(dictionaryId, officeId);
        DictionaryEntry entry = requireEntryInDictionary(entryId, dictionaryId, officeId);
        dataManager.remove(entry);
    }

    private Dictionary requireDictionaryInOffice(UUID dictionaryId, UUID officeId) {
        Dictionary dictionary = dataManager.load(Dictionary.class).id(dictionaryId).optional()
                .orElseThrow(() -> notFound("Dictionary not found"));
        if (dictionary.getOffice() == null || !officeId.equals(dictionary.getOffice().getId())) {
            throw notFound("Dictionary not found");
        }
        return dictionary;
    }

    private DictionaryEntry requireEntryInDictionary(UUID entryId, UUID dictionaryId, UUID officeId) {
        DictionaryEntry entry = dataManager.load(DictionaryEntry.class).id(entryId).optional()
                .orElseThrow(() -> notFound("Dictionary entry not found"));
        if (entry.getDictionary() == null || !dictionaryId.equals(entry.getDictionary().getId())) {
            throw notFound("Dictionary entry not found");
        }
        if (entry.getOffice() == null || !officeId.equals(entry.getOffice().getId())) {
            throw notFound("Dictionary entry not found");
        }
        return entry;
    }

    private void validateDictionaryBody(DictionaryDto body, boolean create) {
        if (body.kind() == null || DictionaryKind.fromId(body.kind()) == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "kind is required");
        }
        if (create && (body.name() == null || body.name().isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "name is required");
        }
    }

    private void validateEntryBody(DictionaryEntryDto body, boolean create) {
        if (create && (body.term() == null || body.term().isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "term is required");
        }
    }

    private void applyEntryBody(DictionaryEntry entry, DictionaryEntryDto body) {
        if (body.term() != null) {
            entry.setTerm(body.term());
        }
        if (body.variants() != null) {
            entry.setVariants(ApiMapperSupport.serializeVariants(body.variants()));
        }
        if (body.preferred() != null) {
            entry.setPreferred(body.preferred());
        }
        if (body.rule() != null) {
            entry.setRule(body.rule());
        }
        if (body.severity() != null) {
            try {
                FindingSeverity severity = ApiMapperSupport.severityFromApi(body.severity());
                entry.setSeverity(severity);
            } catch (IllegalArgumentException exception) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, exception.getMessage());
            }
        }
    }

    private DictionaryDto toDictionaryDto(Dictionary dictionary) {
        DictionaryKind kind = dictionary.getKind();
        return new DictionaryDto(
                dictionary.getId(),
                kind == null ? null : kind.getId(),
                dictionary.getName(),
                dictionary.getIsDefault());
    }

    private DictionaryEntryDto toEntryDto(DictionaryEntry entry) {
        return new DictionaryEntryDto(
                entry.getId(),
                entry.getTerm(),
                ApiMapperSupport.parseVariants(entry.getVariants()),
                entry.getPreferred(),
                entry.getRule(),
                ApiMapperSupport.severityToApi(entry.getSeverity()));
    }

    private static boolean hasQuery(@Nullable String query) {
        return query != null && !query.isBlank();
    }

    private static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, message);
    }
}