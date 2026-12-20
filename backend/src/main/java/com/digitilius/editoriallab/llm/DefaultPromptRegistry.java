// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

@Component
public class DefaultPromptRegistry implements PromptRegistry {

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;

    public DefaultPromptRegistry(DataManager dataManager, SystemAuthenticator systemAuthenticator) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
    }

    @Override
    public PromptVersion approved(String code, UUID officeId) throws PromptNotApprovedException {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(officeId, "officeId");
        PromptVersion version = systemAuthenticator.withSystem(() -> findApproved(code, officeId));
        if (version == null) {
            throw new PromptNotApprovedException(
                    "No approved prompt version for code " + code + " (office " + officeId + ")");
        }
        return version;
    }

    /** The approved version of the office prompt, else of the platform prompt; null when neither has one. */
    private PromptVersion findApproved(String code, UUID officeId) {
        PromptVersion officeVersion = approvedVersion(
                "select pv from editlab_PromptVersion pv join pv.prompt p "
                        + "where p.code = :code and p.office.id = :officeId and pv.status = :status",
                code, officeId);
        if (officeVersion != null) {
            return officeVersion;
        }
        return approvedVersion(
                "select pv from editlab_PromptVersion pv join pv.prompt p "
                        + "where p.code = :code and p.office is null and pv.status = :status",
                code, null);
    }

    private PromptVersion approvedVersion(String query, String code, UUID officeId) {
        var loader = dataManager.load(PromptVersion.class)
                .query(query)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("prompt", FetchPlan.BASE))
                .parameter("code", code)
                .parameter("status", PromptStatus.APPROVED.getId());
        if (officeId != null) {
            loader = loader.parameter("officeId", officeId);
        }
        return loader.maxResults(1).list().stream().findFirst().orElse(null);
    }
}
