// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ModelConnection;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import online.digitilius.llmconnection.LlmConnectionException;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.runtime.LlmProviderRegistry;
import online.digitilius.llmconnection.service.LlmConnectionResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Office and admin BYOK management. All {@link LlmConnection} access runs under {@link SystemAuthenticator}.
 * <p>
 * REST {@link #getCurrentForOffice} / {@link #putForOffice} read and write the <em>newest</em> active office row
 * ({@code order by createdDate desc, id desc}). Older active rows are left unchanged until cleaned up in admin.
 * The gateway {@code ConnectionResolver} still picks the <em>oldest</em> eligible office BYOK when no office-scoped
 * default applies — intentional until aligned in a follow-up.
 */
@Service("editlab_ModelConnectionService")
public class ModelConnectionService {

    private static final Logger LOG = LoggerFactory.getLogger(ModelConnectionService.class);

    private static final Consumer<io.jmix.core.FetchPlanBuilder> CONNECTION_FETCH = fp -> fp
            .addFetchPlan(FetchPlan.BASE)
            .add("office", FetchPlan.INSTANCE_NAME)
            .add("llmConnection", FetchPlan.BASE);

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final LlmConnectionResolver llmConnectionResolver;
    private final LlmProviderRegistry providerRegistry;

    public ModelConnectionService(
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            LlmConnectionResolver llmConnectionResolver,
            LlmProviderRegistry providerRegistry) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.llmConnectionResolver = llmConnectionResolver;
        this.providerRegistry = providerRegistry;
    }

    @Transactional(readOnly = true)
    public Optional<ModelConnectionReadModel> getCurrentForOffice(UUID officeId) {
        Objects.requireNonNull(officeId, "officeId");
        return loadNewestActiveOfficeConnection(officeId).map(this::toReadModel);
    }

    @Transactional
    public ModelConnectionReadModel putForOffice(UUID officeId, ModelConnectionPutCommand command) {
        Objects.requireNonNull(officeId, "officeId");
        validatePutCommand(command);
        validateProvider(command.provider());
        validateBaseUrl(command.baseUrl());

        boolean targetActive = command.active() == null || command.active();

        Optional<ModelConnection> existing = loadNewestActiveOfficeConnection(officeId);
        ModelConnection saved = systemAuthenticator.withSystem(() -> {
            if (existing.isPresent()) {
                return updateOfficeConnection(existing.get(), command, targetActive);
            }
            return createOfficeConnection(officeId, command, targetActive);
        });

        LOG.debug("Saved office model connection id={} officeId={} active={}",
                saved.getId(), officeId, saved.getActive());
        return toReadModel(saved);
    }

    @Transactional(readOnly = true)
    public ModelConnectionReadModel getForAdmin(UUID modelConnectionId) {
        Objects.requireNonNull(modelConnectionId, "modelConnectionId");
        ModelConnection connection = loadModelConnection(modelConnectionId);
        return toReadModel(connection);
    }

    @Transactional
    public ModelConnectionReadModel saveForAdmin(
            @Nullable UUID modelConnectionId,
            ModelConnectionAdminSaveCommand command) {
        validateAdminCommand(command);
        validateProvider(command.provider());
        validateBaseUrlString(command.baseUrl());

        ModelConnection saved = systemAuthenticator.withSystem(() -> {
            if (modelConnectionId == null) {
                return createAdminConnection(command);
            }
            ModelConnection existing = loadModelConnection(modelConnectionId);
            return updateAdminConnection(existing, command);
        });

        LOG.debug("Saved admin model connection id={} officeId={}",
                saved.getId(),
                saved.getOffice() != null ? saved.getOffice().getId() : null);
        return toReadModel(saved);
    }

    private Optional<ModelConnection> loadNewestActiveOfficeConnection(UUID officeId) {
        return dataManager.load(ModelConnection.class)
                .query("select mc from editlab_ModelConnection mc "
                        + "where mc.office.id = :officeId and mc.active = true "
                        + "order by mc.createdDate desc, mc.id desc")
                .parameter("officeId", officeId)
                .fetchPlan(CONNECTION_FETCH)
                .optional();
    }

    private ModelConnection loadModelConnection(UUID id) {
        return dataManager.load(ModelConnection.class)
                .id(id)
                .fetchPlan(CONNECTION_FETCH)
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND,
                        "Model connection not found"));
    }

    private ModelConnection createOfficeConnection(
            UUID officeId, ModelConnectionPutCommand command, boolean active) {
        EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();
        LlmConnection llm = createLlmConnection(command, active);
        ModelConnection mc = dataManager.create(ModelConnection.class);
        mc.setOffice(office);
        mc.setLlmConnection(llm);
        mc.setActive(active);
        mc.setSupportsWebSearch(false);
        return dataManager.save(mc);
    }

    private ModelConnection updateOfficeConnection(
            ModelConnection mc, ModelConnectionPutCommand command, boolean active) {
        LlmConnection llm = requireLlm(mc);
        applyPutFields(llm, command, active);
        mc.setActive(active);
        dataManager.save(llm);
        return dataManager.save(mc);
    }

    private ModelConnection createAdminConnection(ModelConnectionAdminSaveCommand command) {
        LlmConnection llm = createLlmForAdmin(command);
        ModelConnection mc = dataManager.create(ModelConnection.class);
        if (command.officeId() != null) {
            EditorialOffice office = dataManager.load(EditorialOffice.class).id(command.officeId()).one();
            mc.setOffice(office);
        }
        mc.setLlmConnection(llm);
        mc.setActive(command.active());
        mc.setSupportsWebSearch(command.supportsWebSearch());
        return dataManager.save(mc);
    }

    private ModelConnection updateAdminConnection(ModelConnection mc, ModelConnectionAdminSaveCommand command) {
        if (command.officeId() != null) {
            EditorialOffice office = dataManager.load(EditorialOffice.class).id(command.officeId()).one();
            mc.setOffice(office);
        } else {
            mc.setOffice(null);
        }
        mc.setActive(command.active());
        mc.setSupportsWebSearch(command.supportsWebSearch());

        LlmConnection llm = requireLlm(mc);
        boolean llmEnabled = command.active() && command.llmEnabled();
        applyAdminFields(llm, command, llmEnabled);
        dataManager.save(llm);
        return dataManager.save(mc);
    }

    private LlmConnection createLlmConnection(ModelConnectionPutCommand command, boolean hostActive) {
        boolean llmEnabled = hostActive;
        return createBareLlm(command.provider(), command.model(), command.baseUrl(), command.apiKey(), llmEnabled);
    }

    private LlmConnection createLlmForAdmin(ModelConnectionAdminSaveCommand command) {
        boolean llmEnabled = command.active() && command.llmEnabled();
        URI baseUrl = isBlank(command.baseUrl()) ? null : URI.create(command.baseUrl().trim());
        return createBareLlm(command.provider(), command.model(), baseUrl, command.apiKey(), llmEnabled);
    }

    private LlmConnection createBareLlm(
            String provider,
            String model,
            @Nullable URI baseUrlUri,
            @Nullable String apiKey,
            boolean enabled) {
        LlmConnection llm = dataManager.create(LlmConnection.class);
        llm.setCode("mc-" + UUID.randomUUID());
        llm.setName(connectionName(provider, model));
        llm.setPurpose(LlmConnectionPurpose.CHAT);
        llm.setEnabled(enabled);
        applyLlmFields(llm, provider, model, baseUrlUri, apiKey, enabled);
        return dataManager.save(llm);
    }

    private static String connectionName(String provider, String model) {
        return provider + " / " + model;
    }

    private void applyLlmFields(
            LlmConnection llm,
            String provider,
            String model,
            @Nullable URI baseUrlUri,
            @Nullable String apiKey,
            boolean enabled) {
        llm.setProvider(provider.trim());
        llm.setChatModel(model.trim());
        llm.setBaseUrl(baseUrlUri != null ? baseUrlUri.toString() : null);
        llm.setEnabled(enabled);
        if (apiKey != null && !apiKey.isBlank()) {
            llm.setApiKey(apiKey);
        }
    }

    private void applyPutFields(LlmConnection llm, ModelConnectionPutCommand command, boolean active) {
        llm.setProvider(command.provider().trim());
        llm.setChatModel(command.model().trim());
        if (command.baseUrl() != null) {
            llm.setBaseUrl(command.baseUrl().toString());
        }
        llm.setEnabled(active);
        if (command.apiKey() != null && !command.apiKey().isBlank()) {
            llm.setApiKey(command.apiKey());
        }
    }

    private void applyAdminFields(
            LlmConnection llm, ModelConnectionAdminSaveCommand command, boolean llmEnabled) {
        llm.setProvider(command.provider().trim());
        llm.setChatModel(command.model().trim());
        if (command.baseUrl() != null) {
            llm.setBaseUrl(command.baseUrl().isBlank() ? null : command.baseUrl().trim());
        }
        llm.setEnabled(llmEnabled);
        if (command.apiKey() != null && !command.apiKey().isBlank()) {
            llm.setApiKey(command.apiKey());
        }
    }

    private static LlmConnection requireLlm(ModelConnection mc) {
        LlmConnection llm = mc.getLlmConnection();
        if (llm == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "LLM connection is missing");
        }
        return llm;
    }

    private ModelConnectionReadModel toReadModel(ModelConnection mc) {
        LlmConnection llm = requireLlm(mc);
        String provider = llm.getProvider();
        String model = llm.getChatModel();
        String masked = maskApiKey(llm.getId());
        return new ModelConnectionReadModel(
                mc.getId(),
                provider,
                model,
                llm.getBaseUrl(),
                Boolean.TRUE.equals(mc.getSupportsWebSearch()),
                Boolean.TRUE.equals(mc.getActive()),
                masked,
                LlmProviderDataResidency.dataLeavesRussia(provider));
    }

    private String maskApiKey(UUID llmConnectionId) {
        return systemAuthenticator.withSystem(() -> {
            LlmConnectionSnapshot snapshot;
            try {
                snapshot = llmConnectionResolver.resolve(llmConnectionId);
            } catch (LlmConnectionException disabledOrMissing) {
                return ApiKeyMasker.mask(null);
            }
            String apiKey = snapshot.apiKey();
            if (apiKey != null && Objects.equals(apiKey, LlmConnectionSnapshot.REDACTED)) {
                return ApiKeyMasker.mask(null);
            }
            return ApiKeyMasker.mask(apiKey);
        });
    }

    private void validatePutCommand(ModelConnectionPutCommand command) {
        Objects.requireNonNull(command, "command");
        if (isBlank(command.provider())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "provider is required");
        }
        if (isBlank(command.model())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "model is required");
        }
    }

    private void validateAdminCommand(ModelConnectionAdminSaveCommand command) {
        Objects.requireNonNull(command, "command");
        if (isBlank(command.provider())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "provider is required");
        }
        if (isBlank(command.model())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "model is required");
        }
    }

    private void validateProvider(String provider) {
        try {
            providerRegistry.require(provider.trim());
        } catch (LlmConnectionException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION,
                    "Unknown LLM provider: " + provider.trim());
        }
    }

    private static void validateBaseUrl(@Nullable URI baseUrl) {
        if (baseUrl == null) {
            return;
        }
        validateBaseUrlString(baseUrl.toString());
    }

    private static void validateBaseUrlString(@Nullable String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return;
        }
        try {
            URI.create(baseUrl.trim());
        } catch (IllegalArgumentException exception) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "baseUrl must be a valid URI");
        }
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.isBlank();
    }
}