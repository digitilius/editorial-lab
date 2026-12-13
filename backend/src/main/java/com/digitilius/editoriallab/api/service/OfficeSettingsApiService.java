// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.CheckType;
import com.digitilius.editoriallab.api.generated.model.OfficeSettings;
import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.service.EventLog;
import io.jmix.core.DataManager;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

@Service("editlab_OfficeSettingsApiService")
public class OfficeSettingsApiService {

    private final DataManager dataManager;
    private final OfficeAccessService officeAccessService;
    private final ObjectMapper objectMapper;
    private final EventLog eventLog;

    public OfficeSettingsApiService(DataManager dataManager,
                                    OfficeAccessService officeAccessService,
                                    ObjectMapper objectMapper,
                                    EventLog eventLog) {
        this.dataManager = dataManager;
        this.officeAccessService = officeAccessService;
        this.objectMapper = objectMapper;
        this.eventLog = eventLog;
    }

    @Transactional(readOnly = true)
    public OfficeSettings getSettings(UUID userId, UUID officeId) {
        officeAccessService.requireActiveMembership(userId, officeId);
        com.digitilius.editoriallab.entity.OfficeSettings settings = loadOrCreateSettings(officeId);
        return toModel(settings);
    }

    @Transactional
    public OfficeSettings putSettings(UUID userId, UUID officeId, OfficeSettings body) {
        officeAccessService.requireEditor(userId, officeId);
        validateBody(body);

        com.digitilius.editoriallab.entity.OfficeSettings settings = loadOrCreateSettings(officeId);
        applyPutBody(settings, officeId, body);
        settings = dataManager.save(settings);
        eventLog.append(
                EventType.SETTINGS_CHANGED,
                settings.getOffice(),
                null,
                eventLog.resolveActor(officeId),
                "OfficeSettings",
                settings.getId(),
                null);
        return toModel(settings);
    }

    private com.digitilius.editoriallab.entity.OfficeSettings loadOrCreateSettings(UUID officeId) {
        return dataManager.load(com.digitilius.editoriallab.entity.OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .optional()
                .orElseGet(() -> {
                    EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();
                    com.digitilius.editoriallab.entity.OfficeSettings created =
                            dataManager.create(com.digitilius.editoriallab.entity.OfficeSettings.class);
                    created.setOffice(office);
                    created.setEnabledChecks(null);
                    return created;
                });
    }

    private void applyPutBody(com.digitilius.editoriallab.entity.OfficeSettings settings, UUID officeId,
                              OfficeSettings body) {
        if (body.getTypographyRules() == null) {
            settings.setTypographyRules(null);
        } else {
            try {
                settings.setTypographyRules(objectMapper.writeValueAsString(body.getTypographyRules()));
            } catch (Exception exception) {
                throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION,
                        "typographyRules must be valid JSON");
            }
        }
        settings.setEnabledChecks(ApiMapperSupport.serializeApiCheckTypes(body.getEnabledChecks()));

        applyNullableDictionaryRef(settings::setStyleguide, body.getStyleguide(), officeId);
        applyNullableDictionaryRef(settings::setGlossary, body.getGlossary(), officeId);
    }

    private void applyNullableDictionaryRef(
            java.util.function.Consumer<Dictionary> setter,
            JsonNullable<UUID> ref,
            UUID officeId) {
        // PUT replaces the settings: an absent reference clears it, as before step 1.4.
        UUID dictionaryId = ref == null || !ref.isPresent() ? null : ref.get();
        if (dictionaryId == null) {
            setter.accept(null);
        } else {
            setter.accept(resolveDictionary(dictionaryId, officeId));
        }
    }

    private Dictionary resolveDictionary(UUID dictionaryId, UUID officeId) {
        Dictionary dictionary = dataManager.load(Dictionary.class).id(dictionaryId).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Dictionary not found"));
        if (dictionary.getOffice() == null || !officeId.equals(dictionary.getOffice().getId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Dictionary not found");
        }
        return dictionary;
    }

    private void validateBody(OfficeSettings body) {
        if (body.getEnabledChecks() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "enabledChecks is required");
        }
        try {
            ApiMapperSupport.validateApiCheckTypes(body.getEnabledChecks());
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, exception.getMessage());
        }
    }

    private OfficeSettings toModel(com.digitilius.editoriallab.entity.OfficeSettings settings) {
        OfficeSettings model = new OfficeSettings();
        model.setTypographyRules(parseTypography(settings.getTypographyRules()));
        model.setEnabledChecks(toApiCheckTypes(ApiMapperSupport.parseEnabledChecks(settings.getEnabledChecks())));
        UUID styleguide = settings.getStyleguide() == null ? null : settings.getStyleguide().getId();
        UUID glossary = settings.getGlossary() == null ? null : settings.getGlossary().getId();
        if (styleguide != null) {
            model.setStyleguide(JsonNullable.of(styleguide));
        }
        if (glossary != null) {
            model.setGlossary(JsonNullable.of(glossary));
        }
        return model;
    }

    private Object parseTypography(String stored) {
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(stored, Object.class);
        } catch (Exception exception) {
            return null;
        }
    }

    private static List<CheckType> toApiCheckTypes(List<String> stored) {
        return stored.stream().map(CheckType::fromValue).toList();
    }
}