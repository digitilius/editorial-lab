// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.publication.adapter.PublicationAdapterRegistry;
import com.digitilius.editoriallab.process.worker.ExternalJobPermanentFailureException;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlanBuilder;
import java.util.List;
import java.util.function.Consumer;
import java.util.UUID;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

@Component("editlab_PublicationTargetResolver")
public class PublicationTargetResolver {

    private static final Consumer<FetchPlanBuilder> PUBLISH_TARGET_FETCH_PLAN = builder -> builder
            .addFetchPlan(FetchPlan.BASE)
            .add("office", FetchPlan.BASE)
            .add("credentialsEncrypted");

    private final DataManager dataManager;
    private final PublicationAdapterRegistry adapterRegistry;

    public PublicationTargetResolver(DataManager dataManager, PublicationAdapterRegistry adapterRegistry) {
        this.dataManager = dataManager;
        this.adapterRegistry = adapterRegistry;
    }

    public Resolution resolve(
            UUID officeId,
            @Nullable String processTargetKey,
            @Nullable UUID publicationTargetId) throws ExternalJobPermanentFailureException {
        if (processTargetKey != null && !processTargetKey.isBlank()) {
            PublicationTarget target = dataManager.load(PublicationTarget.class)
                    .query("select t from editlab_PublicationTarget t "
                            + "where t.office.id = :officeId and t.targetKey = :key")
                    .parameter("officeId", officeId)
                    .parameter("key", processTargetKey.strip())
                    .fetchPlan(PUBLISH_TARGET_FETCH_PLAN)
                    .optional()
                    .orElse(null);
            if (target == null) {
                throw new ExternalJobPermanentFailureException(
                        "Publication target not found for targetKey: " + processTargetKey.strip());
            }
            return finish(target);
        }
        if (publicationTargetId != null) {
            PublicationTarget target = dataManager.load(PublicationTarget.class)
                    .id(publicationTargetId)
                    .fetchPlan(PUBLISH_TARGET_FETCH_PLAN)
                    .optional()
                    .orElse(null);
            if (target == null) {
                throw new ExternalJobPermanentFailureException(
                        "Publication target not found: " + publicationTargetId);
            }
            if (target.getOffice() == null || !officeId.equals(target.getOffice().getId())) {
                throw new ExternalJobPermanentFailureException("Publication target is not in this office");
            }
            return finish(target);
        }
        List<PublicationTarget> active = dataManager.load(PublicationTarget.class)
                .query("select t from editlab_PublicationTarget t where t.office.id = :officeId "
                        + "and (t.active = true or t.active is null)")
                .parameter("officeId", officeId)
                .fetchPlan(PUBLISH_TARGET_FETCH_PLAN)
                .list();
        if (active.isEmpty()) {
            return Resolution.manual("no active publication target configured");
        }
        if (active.size() > 1) {
            throw new ExternalJobPermanentFailureException(
                    "Multiple active publication targets; set targetKey or publication targetId");
        }
        return finish(active.getFirst());
    }

    private Resolution finish(PublicationTarget target) throws ExternalJobPermanentFailureException {
        if (Boolean.FALSE.equals(target.getActive())) {
            return Resolution.manual("publication target is inactive: " + target.getTargetKey());
        }
        if (!adapterRegistry.isKnownType(target.getAdapterType())) {
            throw new ExternalJobPermanentFailureException(
                    "Unknown publication adapterType: " + target.getAdapterType());
        }
        return Resolution.use(target);
    }

    public sealed interface Resolution permits Resolution.Use, Resolution.Manual {

        static Resolution use(PublicationTarget target) {
            return new Use(target);
        }

        static Resolution manual(String reason) {
            return new Manual(reason);
        }

        record Use(PublicationTarget target) implements Resolution {}

        record Manual(String reason) implements Resolution {}
    }
}