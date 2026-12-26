// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import java.util.Map;
import online.digitilius.llmconnection.runtime.LlmApiKeyEncryptor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_PublicationCredentialsEncryptor")
public class PublicationCredentialsEncryptor {

    private final LlmApiKeyEncryptor llmApiKeyEncryptor;
    private final ObjectMapper objectMapper;

    public PublicationCredentialsEncryptor(LlmApiKeyEncryptor llmApiKeyEncryptor, ObjectMapper objectMapper) {
        this.llmApiKeyEncryptor = llmApiKeyEncryptor;
        this.objectMapper = objectMapper;
    }

    public boolean canEncrypt() {
        return llmApiKeyEncryptor.canEncrypt();
    }

    public String encryptJson(Map<String, String> credentials) {
        if (!canEncrypt()) {
            throw new IllegalStateException("Credential encryption is not configured");
        }
        try {
            String json = objectMapper.writeValueAsString(credentials);
            return llmApiKeyEncryptor.encrypt(json);
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Invalid credentials map", exception);
        }
    }

    public Map<String, String> decryptJson(String encrypted) {
        if (encrypted == null || encrypted.isBlank()) {
            return Map.of();
        }
        String json = llmApiKeyEncryptor.decrypt(encrypted);
        try {
            @SuppressWarnings("unchecked")
            Map<String, String> map = objectMapper.readValue(json, Map.class);
            return map;
        } catch (JacksonException exception) {
            throw new IllegalStateException("Stored credentials are invalid", exception);
        }
    }
}