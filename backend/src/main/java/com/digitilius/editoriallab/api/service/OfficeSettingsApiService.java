// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.dto.OfficeSettingsDto;
import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.mapper.ApiMapperSupport;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeSettings;
import io.jmix.core.DataManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

@Service("editlab_OfficeSettingsApiService")
public class OfficeSettingsApiService {

    private final DataManager dataManager;
    private final OfficeAccessService officeAccessService;
    private final ObjectMapper objectMapper;

    public OfficeSettingsApiService(DataManager dataManager,
                                    OfficeAccessService officeAccessService,
                                    ObjectMapper objectMapper) {
        this.dataManager = dataManager;
        this.officeAccessService = officeAccessService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public OfficeSettingsDto getSettings(UUID userId, UUID officeId) {
        officeAccessService.requireActiveMembership(userId, officeId);
        OfficeSettings settings = loadOrCreateSettings(officeId);
        return toDto(settings);
    }

    @Transactional
    public OfficeSettingsDto putSettings(UUID userId, UUID officeId, OfficeSettingsDto body) {
        officeAccessService.requireEditor(userId, officeId);
        validateBody(body);

        OfficeSettings settings = loadOrCreateSettings(officeId);
        applyPutBody(settings, officeId, body);
        settings = dataManager.save(settings);
        return toDto(settings);
    }

    private OfficeSettings loadOrCreateSettings(UUID officeId) {
        return dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .optional()
                .orElseGet(() -> {
                    EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();
                    OfficeSettings created = dataManager.create(OfficeSettings.class);
                    created.setOffice(office);
                    created.setEnabledChecks(null);
                    return created;
                });
    }

    private void applyPutBody(OfficeSettings settings, UUID officeId, OfficeSettingsDto body) {
        if (body.typographyRules() == null || body.typographyRules().isNull()) {
            settings.setTypographyRules(null);
        } else {
            settings.setTypographyRules(body.typographyRules().toString());
        }
        settings.setEnabledChecks(ApiMapperSupport.serializeEnabledChecks(body.enabledChecks()));
        settings.setStyleguide(body.styleguide() == null ? null : resolveDictionary(body.styleguide(), officeId));
        settings.setGlossary(body.glossary() == null ? null : resolveDictionary(body.glossary(), officeId));
    }

    private Dictionary resolveDictionary(UUID dictionaryId, UUID officeId) {
        Dictionary dictionary = dataManager.load(Dictionary.class).id(dictionaryId).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Dictionary not found"));
        if (dictionary.getOffice() == null || !officeId.equals(dictionary.getOffice().getId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Dictionary not found");
        }
        return dictionary;
    }

    private void validateBody(OfficeSettingsDto body) {
        if (body.enabledChecks() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "enabledChecks is required");
        }
        try {
            ApiMapperSupport.validateEnabledChecks(body.enabledChecks());
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, exception.getMessage());
        }
    }

    private OfficeSettingsDto toDto(OfficeSettings settings) {
        JsonNode typography = parseTypography(settings.getTypographyRules());
        List<String> enabledChecks = ApiMapperSupport.parseEnabledChecks(settings.getEnabledChecks());
        UUID styleguide = settings.getStyleguide() == null ? null : settings.getStyleguide().getId();
        UUID glossary = settings.getGlossary() == null ? null : settings.getGlossary().getId();
        return new OfficeSettingsDto(typography, enabledChecks, styleguide, glossary);
    }

    private JsonNode parseTypography(String stored) {
        if (stored == null || stored.isBlank()) {
            return objectMapper.nullNode();
        }
        try {
            return objectMapper.readTree(stored);
        } catch (Exception exception) {
            return objectMapper.nullNode();
        }
    }
}