// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

@Component("editlab_GlossaryTermApprovalProcessStarter")
public class GlossaryTermApprovalProcessStarter {

    private static final Logger log = LoggerFactory.getLogger(GlossaryTermApprovalProcessStarter.class);

    private final EngineClient engineClient;
    private final EngineProperties properties;
    private final ProcessDeployer processDeployer;
    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;

    public GlossaryTermApprovalProcessStarter(EngineClient engineClient,
                                              EngineProperties properties,
                                              ProcessDeployer processDeployer,
                                              DataManager dataManager,
                                              SystemAuthenticator systemAuthenticator) {
        this.engineClient = engineClient;
        this.properties = properties;
        this.processDeployer = processDeployer;
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
    }

    /**
     * Starts glossaryTermApproval when the office has an active process and the entry is pending review.
     *
     * @return process instance id, or empty when skipped or engine disabled
     */
    public java.util.Optional<String> startIfNeeded(UUID entryId) {
        if (!properties.isEnabled()) {
            return java.util.Optional.empty();
        }
        return systemAuthenticator.withSystem(() -> {
            DictionaryEntry entry = dataManager.load(DictionaryEntry.class)
                    .id(entryId)
                    .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                    .optional()
                    .orElse(null);
            if (entry == null || entry.getStatus() != DictionaryEntryStatus.PENDING_REVIEW) {
                return java.util.Optional.empty();
            }
            UUID officeId = entry.getOffice().getId();
            if (!hasActiveGlossaryProcess(officeId)) {
                return java.util.Optional.empty();
            }
            String tenantId = officeId.toString();
            String businessKey = entryId.toString();
            processDeployer.ensureDeployed(officeId);

            List<EngineProcessInstance> running = engineClient.findProcessInstances(tenantId, businessKey).stream()
                    .filter(pi -> !pi.ended())
                    .filter(pi -> GlossaryTermApprovalProcess.PROCESS_KEY.equals(processKeyOf(pi)))
                    .toList();
            if (!running.isEmpty()) {
                log.debug("Entry {} already has running glossaryTermApproval {}", entryId, running.getFirst().id());
                return java.util.Optional.of(running.getFirst().id());
            }
            Map<String, String> variables = new LinkedHashMap<>();
            variables.put(GlossaryTermApprovalProcess.VAR_ENTRY_ID, businessKey);
            variables.put(GlossaryTermApprovalProcess.VAR_OFFICE_ID, tenantId);
            String processInstanceId = engineClient
                    .startProcess(GlossaryTermApprovalProcess.PROCESS_KEY, businessKey, tenantId, variables)
                    .id();
            log.info("Started glossaryTermApproval {} for entry {}", processInstanceId, entryId);
            return java.util.Optional.of(processInstanceId);
        });
    }

    public boolean hasActiveGlossaryProcess(UUID officeId) {
        return systemAuthenticator.withSystem(() -> dataManager.loadValue(
                        "select count(op) from editlab_OfficeProcess op where op.office.id = :officeId "
                                + "and op.processKey = :key and op.subjectType = :subject and op.active = true",
                        Long.class)
                .parameter("officeId", officeId)
                .parameter("key", GlossaryTermApprovalProcess.PROCESS_KEY)
                .parameter("subject", WorkSubjectType.GLOSSARY_ENTRY.getId())
                .one() > 0);
    }

    public java.util.Optional<OfficeProcess> findActiveGlossaryOfficeProcess(UUID officeId) {
        return systemAuthenticator.withSystem(() -> dataManager.load(OfficeProcess.class)
                .query("select op from editlab_OfficeProcess op where op.office.id = :officeId "
                        + "and op.processKey = :key and op.subjectType = :subject and op.active = true")
                .parameter("officeId", officeId)
                .parameter("key", GlossaryTermApprovalProcess.PROCESS_KEY)
                .parameter("subject", WorkSubjectType.GLOSSARY_ENTRY.getId())
                .optional());
    }

    /**
     * The Flowable REST API returns {@code processDefinitionId} ({@code key:version:id}) and may omit
     * {@code processDefinitionKey}; derive the key from the id when needed.
     */
    @Nullable
    static String processKeyOf(EngineProcessInstance instance) {
        String key = instance.processDefinitionKey();
        if (key != null && !key.isBlank()) {
            return key;
        }
        String id = instance.processDefinitionId();
        if (id == null || id.isBlank()) {
            return null;
        }
        int colon = id.indexOf(':');
        return colon > 0 ? id.substring(0, colon) : id;
    }
}
