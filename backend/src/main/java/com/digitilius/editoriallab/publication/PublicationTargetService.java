// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.publication.adapter.PublicationAdapterRegistry;
import io.jmix.core.DataManager;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

@Service("editlab_PublicationTargetService")
public class PublicationTargetService {

    private final DataManager dataManager;
    private final PublicationCredentialsEncryptor encryptor;
    private final PublicationAdapterRegistry adapterRegistry;

    public PublicationTargetService(
            DataManager dataManager,
            PublicationCredentialsEncryptor encryptor,
            PublicationAdapterRegistry adapterRegistry) {
        this.dataManager = dataManager;
        this.encryptor = encryptor;
        this.adapterRegistry = adapterRegistry;
    }

    public void validateAdapterType(String adapterType) {
        if (adapterType == null || adapterType.isBlank()) {
            throw validation("adapterType is required");
        }
        if (!adapterRegistry.isKnownType(adapterType)) {
            throw validation("Unknown adapterType: " + adapterType.strip());
        }
    }

    public void applyCredentials(
            PublicationTarget target,
            @Nullable Map<String, String> credentials,
            boolean requireOnCreate) {
        if (credentials == null || credentials.isEmpty()) {
            if (requireOnCreate) {
                throw validation("credentials are required");
            }
            return;
        }
        if (!encryptor.canEncrypt()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.VALIDATION,
                    "Credential encryption is not configured");
        }
        Map<String, String> copy = new HashMap<>();
        credentials.forEach((key, value) -> {
            if (value != null && !value.isBlank()) {
                copy.put(key, value.strip());
            }
        });
        if (requireOnCreate && copy.isEmpty()) {
            throw validation("credentials are required");
        }
        if (copy.isEmpty()) {
            return;
        }
        target.setCredentialsEncrypted(encryptor.encryptJson(copy));
    }

    public void mergeCredentialsFromUi(
            PublicationTarget target,
            @Nullable String username,
            @Nullable String applicationPassword,
            boolean isNew) {
        boolean passwordProvided = applicationPassword != null && !applicationPassword.isBlank();
        boolean usernameProvided = username != null && !username.isBlank();
        if (!passwordProvided && !usernameProvided) {
            if (isNew) {
                throw validation("credentials are required");
            }
            return;
        }
        Map<String, String> merged = new HashMap<>();
        if (!isNew && target.getCredentialsEncrypted() != null) {
            merged.putAll(encryptor.decryptJson(target.getCredentialsEncrypted()));
        }
        if (usernameProvided) {
            merged.put("username", username.strip());
        }
        if (passwordProvided) {
            merged.put("applicationPassword", applicationPassword);
        }
        if (isNew && (!merged.containsKey("username") || !merged.containsKey("applicationPassword"))) {
            throw validation("username and applicationPassword are required");
        }
        applyCredentials(target, merged, false);
    }

    @Nullable
    public String decryptUsername(PublicationTarget target) {
        if (target.getCredentialsEncrypted() == null || target.getCredentialsEncrypted().isBlank()) {
            return null;
        }
        return encryptor.decryptJson(target.getCredentialsEncrypted()).get("username");
    }

    public boolean hasStoredCredentials(PublicationTarget target) {
        return target.getCredentialsEncrypted() != null && !target.getCredentialsEncrypted().isBlank();
    }

    public PublicationTarget create(
            EditorialOffice office,
            String adapterType,
            String targetKey,
            String endpoint,
            Map<String, String> credentials) {
        validateAdapterType(adapterType);
        String normalizedEndpoint = PublicationEndpointValidator.validateAndNormalize(endpoint);
        String key = targetKey == null ? "" : targetKey.strip();
        if (key.isEmpty()) {
            throw validation("targetKey is required");
        }
        if (existsTargetKey(office.getId(), key)) {
            throw conflict("Duplicate targetKey in this office");
        }
        PublicationTarget target = dataManager.create(PublicationTarget.class);
        target.setOffice(office);
        target.setAdapterType(adapterType.strip().toLowerCase());
        target.setTargetKey(key);
        target.setEndpoint(normalizedEndpoint);
        target.setActive(true);
        applyCredentials(target, credentials, true);
        return dataManager.save(target);
    }

    private boolean existsTargetKey(UUID officeId, String targetKey) {
        return dataManager.load(PublicationTarget.class)
                .query("select t from editlab_PublicationTarget t where t.office.id = :officeId and t.targetKey = :key")
                .parameter("officeId", officeId)
                .parameter("key", targetKey)
                .optional()
                .isPresent();
    }

    private static ApiException validation(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, detail);
    }

    private static ApiException conflict(String detail) {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, detail);
    }
}