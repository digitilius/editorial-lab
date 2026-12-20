// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Purpose;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlanBuilder;
import io.jmix.core.security.SystemAuthenticator;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.service.LlmConnectionResolver;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

@Component
public class DefaultConnectionResolver implements ConnectionResolver {

    static final String CONNECTION_NOT_CONFIGURED = "connectionNotConfigured";

    private static final Consumer<FetchPlanBuilder> MODEL_CONNECTION_PLAN = fp -> fp
            .addFetchPlan(FetchPlan.BASE)
            .add("office", FetchPlan.INSTANCE_NAME)
            .add("llmConnection", FetchPlan.BASE);

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final LlmConnectionResolver llmConnectionResolver;

    public DefaultConnectionResolver(
            DataManager dataManager,
            SystemAuthenticator systemAuthenticator,
            LlmConnectionResolver llmConnectionResolver) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.llmConnectionResolver = llmConnectionResolver;
    }

    @Override
    public ResolvedConnection resolve(UUID officeId, Purpose purpose, ModelHint hint) throws LlmException {
        Objects.requireNonNull(officeId, "officeId");
        Objects.requireNonNull(purpose, "purpose");
        ResolvedConnection resolved = systemAuthenticator.withSystem(() -> resolveUnderSystem(officeId, purpose));
        if (resolved == null) {
            throw new LlmException(CONNECTION_NOT_CONFIGURED, "No active model connection is configured");
        }
        return resolved;
    }

    /** Returns null when no eligible connection exists. */
    @Nullable
    private ResolvedConnection resolveUnderSystem(UUID officeId, Purpose purpose) {
        LlmConnectionPurpose requiredPurpose = requiredAddonPurpose(purpose);

        OfficeSettings settings = dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("defaultModelConnection", MODEL_CONNECTION_PLAN))
                .optional()
                .orElse(null);

        ModelConnection defaultConnection =
                settings != null ? settings.getDefaultModelConnection() : null;

        List<ModelConnection> officeConnections = dataManager.load(ModelConnection.class)
                .query("select mc from editlab_ModelConnection mc "
                        + "where mc.office.id = :officeId and mc.active = true "
                        + "order by mc.createdDate asc, mc.id asc")
                .parameter("officeId", officeId)
                .fetchPlan(MODEL_CONNECTION_PLAN)
                .list();
        List<ModelConnection> eligibleOffice = officeConnections.stream()
                .filter(mc -> isEligible(mc, requiredPurpose))
                .toList();

        if (defaultConnection != null
                && isOfficeScopedDefault(defaultConnection, officeId)
                && isEligible(defaultConnection, requiredPurpose)) {
            return toResolved(defaultConnection);
        }

        if (!eligibleOffice.isEmpty()) {
            return toResolved(eligibleOffice.getFirst());
        }

        if (defaultConnection != null && isEligible(defaultConnection, requiredPurpose)) {
            return toResolved(defaultConnection);
        }

        List<ModelConnection> platformConnections = dataManager.load(ModelConnection.class)
                .query("select mc from editlab_ModelConnection mc "
                        + "where mc.office is null and mc.active = true "
                        + "order by mc.createdDate asc, mc.id asc")
                .fetchPlan(MODEL_CONNECTION_PLAN)
                .list();
        List<ModelConnection> eligiblePlatform = platformConnections.stream()
                .filter(mc -> isEligible(mc, requiredPurpose))
                .toList();

        if (!eligiblePlatform.isEmpty()) {
            return toResolved(eligiblePlatform.getFirst());
        }

        return null;
    }

    private static boolean isOfficeScopedDefault(ModelConnection defaultConnection, UUID officeId) {
        return defaultConnection.getOffice() != null
                && officeId.equals(defaultConnection.getOffice().getId());
    }

    private boolean isEligible(ModelConnection modelConnection, LlmConnectionPurpose requiredPurpose) {
        if (!Boolean.TRUE.equals(modelConnection.getActive())) {
            return false;
        }
        LlmConnection llmConnection = modelConnection.getLlmConnection();
        if (llmConnection == null || !Boolean.TRUE.equals(llmConnection.getEnabled())) {
            return false;
        }
        return matchesPurpose(llmConnection.getPurpose(), requiredPurpose);
    }

    private ResolvedConnection toResolved(ModelConnection modelConnection) {
        LlmConnectionSnapshot snapshot =
                llmConnectionResolver.resolve(modelConnection.getLlmConnection().getId());
        boolean ownKey = modelConnection.getOffice() != null;
        return new ResolvedConnection(modelConnection, snapshot, ownKey);
    }

    private static LlmConnectionPurpose requiredAddonPurpose(Purpose purpose) {
        Objects.requireNonNull(purpose);
        // CHECK, WRITING, and CHAT use chat-capable add-on connections in MVP.
        return LlmConnectionPurpose.CHAT;
    }

    private static boolean matchesPurpose(
            @Nullable LlmConnectionPurpose actual, LlmConnectionPurpose required) {
        LlmConnectionPurpose effective = actual == null ? LlmConnectionPurpose.BOTH : actual;
        if (required == LlmConnectionPurpose.BOTH) {
            return effective == LlmConnectionPurpose.BOTH;
        }
        return effective == required || effective == LlmConnectionPurpose.BOTH;
    }
}