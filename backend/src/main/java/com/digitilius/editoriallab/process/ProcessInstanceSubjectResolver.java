// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.service.OfficeProcessService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Resolves the work subject of a Flowable process instance from engine metadata and office process
 * configuration ({@code businessKey} is the subject id).
 */
@Service
public class ProcessInstanceSubjectResolver {

    private final EngineClient engineClient;
    private final DataManager dataManager;
    private final OfficeProcessService officeProcessService;
    private final SystemAuthenticator systemAuthenticator;
    private final ProcessDefinitionKeyResolver processDefinitionKeyResolver;

    public ProcessInstanceSubjectResolver(EngineClient engineClient,
                                          DataManager dataManager,
                                          OfficeProcessService officeProcessService,
                                          SystemAuthenticator systemAuthenticator,
                                          ProcessDefinitionKeyResolver processDefinitionKeyResolver) {
        this.engineClient = engineClient;
        this.dataManager = dataManager;
        this.officeProcessService = officeProcessService;
        this.systemAuthenticator = systemAuthenticator;
        this.processDefinitionKeyResolver = processDefinitionKeyResolver;
    }

    /**
     * Resolves a subject from webhook fields and/or engine REST (process definition key, business key,
     * tenant).
     */
    public Optional<WorkSubjectRef> resolve(@Nullable String processInstanceId,
                                            @Nullable String businessKey,
                                            @Nullable String tenantId) {
        if (processInstanceId == null || processInstanceId.isBlank()) {
            return Optional.empty();
        }
        return systemAuthenticator.withSystem(() -> {
            Optional<Article> articleByProcess = dataManager.load(Article.class)
                    .query("select e from editlab_Article e where e.processInstanceId = :pid")
                    .parameter("pid", processInstanceId)
                    .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                    .optional();
            if (articleByProcess.isPresent()) {
                Article article = articleByProcess.get();
                UUID officeId = article.getOffice().getId();
                EngineMetadata metadata = readEngineMetadata(processInstanceId);
                String processDefinitionKey = resolveProcessDefinitionKey(
                        officeId, metadata.processDefinitionKey());
                return Optional.of(new WorkSubjectRef(
                        WorkSubjectType.ARTICLE,
                        article.getId(),
                        officeId,
                        businessKey != null ? businessKey : article.getId().toString(),
                        processDefinitionKey));
            }

            Optional<Digest> digestByProcess = dataManager.load(Digest.class)
                    .query("select d from editlab_Digest d where d.processInstanceId = :pid")
                    .parameter("pid", processInstanceId)
                    .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                    .optional();
            if (digestByProcess.isPresent()) {
                Digest digest = digestByProcess.get();
                UUID officeId = digest.getOffice().getId();
                EngineMetadata metadata = readEngineMetadata(processInstanceId);
                String processDefinitionKey = metadata.processDefinitionKey() != null
                        ? metadata.processDefinitionKey()
                        : digest.getProcessKey();
                return Optional.of(new WorkSubjectRef(
                        WorkSubjectType.DIGEST,
                        digest.getId(),
                        officeId,
                        businessKey != null ? businessKey : digest.getId().toString(),
                        processDefinitionKey));
            }

            EngineMetadata metadata = readEngineMetadata(processInstanceId);
            String resolvedBusinessKey = firstNonBlank(businessKey, metadata.businessKey());
            String resolvedTenantId = firstNonBlank(tenantId, metadata.tenantId());
            String processDefinitionKey = metadata.processDefinitionKey();

            if (resolvedBusinessKey == null || resolvedTenantId == null) {
                return Optional.empty();
            }
            UUID officeId;
            UUID subjectId;
            try {
                officeId = UUID.fromString(resolvedTenantId);
                subjectId = UUID.fromString(resolvedBusinessKey);
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
            WorkSubjectType subjectType = resolveSubjectType(officeId, processDefinitionKey);
            if (subjectType == null) {
                return Optional.empty();
            }
            if (subjectType == WorkSubjectType.ARTICLE) {
                Optional<Article> byId = dataManager.load(Article.class)
                        .id(subjectId)
                        .fetchPlan(builder -> builder.add("office"))
                        .optional();
                if (byId.isEmpty() || !byId.get().getOffice().getId().equals(officeId)) {
                    return Optional.empty();
                }
            } else if (subjectType == WorkSubjectType.DIGEST) {
                Optional<Digest> byId = dataManager.load(Digest.class)
                        .id(subjectId)
                        .fetchPlan(builder -> builder.add("office"))
                        .optional();
                if (byId.isEmpty() || !byId.get().getOffice().getId().equals(officeId)) {
                    return Optional.empty();
                }
            } else if (subjectType == WorkSubjectType.GLOSSARY_ENTRY) {
                Optional<DictionaryEntry> byId = dataManager.load(DictionaryEntry.class)
                        .id(subjectId)
                        .fetchPlan(builder -> builder.add("office"))
                        .optional();
                if (byId.isEmpty() || !byId.get().getOffice().getId().equals(officeId)) {
                    return Optional.empty();
                }
            }
            processDefinitionKey = resolveProcessDefinitionKey(officeId, processDefinitionKey);
            return Optional.of(new WorkSubjectRef(
                    subjectType, subjectId, officeId, resolvedBusinessKey, processDefinitionKey));
        });
    }

    /**
     * The Flowable REST API returns {@code processDefinitionId} ({@code key:version:id}) but no
     * {@code processDefinitionKey}, so the key is derived through {@link ProcessDefinitionKeyResolver}.
     */
    private EngineMetadata readEngineMetadata(String processInstanceId) {
        String processDefinitionKey = processDefinitionKeyResolver.resolve(processInstanceId).orElse(null);
        Optional<EngineProcessInstance> runtime = engineClient.getProcessInstance(processInstanceId);
        if (runtime.isPresent()) {
            EngineProcessInstance instance = runtime.get();
            if (instance.processDefinitionKey() != null
                    || instance.businessKey() != null
                    || instance.tenantId() != null) {
                return new EngineMetadata(
                        processDefinitionKey != null ? processDefinitionKey : instance.processDefinitionKey(),
                        instance.businessKey(),
                        instance.tenantId());
            }
        }
        return engineClient.getHistoricProcessInstance(processInstanceId)
                .map(h -> new EngineMetadata(
                        processDefinitionKey != null ? processDefinitionKey : h.processDefinitionKey(),
                        h.businessKey(),
                        h.tenantId()))
                .orElse(new EngineMetadata(processDefinitionKey, null, null));
    }

    @Nullable
    private static String firstNonBlank(@Nullable String primary, @Nullable String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        return (fallback != null && !fallback.isBlank()) ? fallback : null;
    }

    @Nullable
    private WorkSubjectType resolveSubjectType(UUID officeId, @Nullable String processDefinitionKey) {
        if (processDefinitionKey == null || processDefinitionKey.isBlank()) {
            return null;
        }
        return officeProcessService
                .subjectTypeForOfficeAndProcessKey(officeId, processDefinitionKey)
                .or(() -> ProcessSubjectRegistry.subjectTypeOfProcessKey(processDefinitionKey))
                .orElse(null);
    }

    private String resolveProcessDefinitionKey(UUID officeId, @Nullable String processDefinitionKey) {
        if (processDefinitionKey != null && !processDefinitionKey.isBlank()) {
            return processDefinitionKey;
        }
        return officeProcessService
                .subjectTypeForOfficeAndProcessKey(officeId, ArticleCycleProcess.PROCESS_KEY)
                .map(ignored -> ArticleCycleProcess.PROCESS_KEY)
                .orElse(ArticleCycleProcess.PROCESS_KEY);
    }

    private record EngineMetadata(@Nullable String processDefinitionKey,
                                  @Nullable String businessKey,
                                  @Nullable String tenantId) {
    }
}
