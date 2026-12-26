// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.ActionRequest;
import com.digitilius.editoriallab.api.generated.model.DictionaryEntryStatus;
import com.digitilius.editoriallab.api.generated.model.GlossaryActionButton;
import com.digitilius.editoriallab.api.generated.model.GlossaryActionPanel;
import com.digitilius.editoriallab.api.generated.model.GlossaryPanelAction;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.service.MembershipService;
import com.digitilius.editoriallab.service.glossary.GlossaryDecisionService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_GlossaryEntryActionService")
public class GlossaryEntryActionService {

    private static final String LABEL_APPROVE = "Утвердить";
    private static final String LABEL_REJECT = "Отклонить";

    private final DataManager dataManager;
    private final MembershipService membershipService;
    private final EngineClient engineClient;
    private final EngineProperties engineProperties;
    private final GlossaryTermApprovalProcessStarter processStarter;
    private final GlossaryDecisionService glossaryDecisionService;
    private final TaskProjection taskProjection;
    private final SystemAuthenticator systemAuthenticator;

    public GlossaryEntryActionService(DataManager dataManager,
                                      MembershipService membershipService,
                                      EngineClient engineClient,
                                      EngineProperties engineProperties,
                                      GlossaryTermApprovalProcessStarter processStarter,
                                      GlossaryDecisionService glossaryDecisionService,
                                      TaskProjection taskProjection,
                                      SystemAuthenticator systemAuthenticator) {
        this.dataManager = dataManager;
        this.membershipService = membershipService;
        this.engineClient = engineClient;
        this.engineProperties = engineProperties;
        this.processStarter = processStarter;
        this.glossaryDecisionService = glossaryDecisionService;
        this.taskProjection = taskProjection;
        this.systemAuthenticator = systemAuthenticator;
    }

    /**
     * Not transactional on purpose: engine calls (complete) make the engine deliver webhooks back into
     * this application, and webhook reconciliation must not wait on rows locked by this request.
     * Database writes happen in {@link GlossaryDecisionService#applyDecision} in its own transaction.
     */
    public GlossaryActionPanel perform(UUID entryId, GlossaryPanelAction action, ActionRequest body, UUID userId) {
        if (!engineProperties.isEnabled()) {
            throw engineUnavailable();
        }
        DictionaryEntry entry = dataManager.load(DictionaryEntry.class)
                .id(entryId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office"))
                .optional()
                .orElseThrow(() -> notFound());
        UUID officeId = entry.getOffice().getId();
        requireEditor(userId, officeId);

        if (!processStarter.hasActiveGlossaryProcess(officeId)) {
            throw conflict("Office has no active glossaryTermApproval process; use direct glossary-decisions");
        }
        glossaryDecisionService.requirePendingReview(entry);

        String termDecision = mapDecision(action);
        String rationale = firstNonBlank(body == null ? null : body.getReason(), body == null ? null : body.getComment());

        Membership editor = membershipService.findActiveMembership(userId, officeId).orElseThrow(this::noMembership);
        String processInstanceId = processStarter.startIfNeeded(entryId)
                .orElseGet(() -> findRunningGlossaryInstance(officeId, entryId)
                        .orElseThrow(() -> conflict("glossaryTermApproval instance is not available")));

        EngineTask approveTask = findOpenApproveTask(processInstanceId);
        if (approveTask == null) {
            throw conflict("Glossary term approval task is not available");
        }

        claimIfFree(approveTask, editor.getId().toString());

        Map<String, String> variables = new LinkedHashMap<>();
        variables.put(GlossaryTermApprovalProcess.VAR_TERM_DECISION, termDecision);
        variables.put(GlossaryTermApprovalProcess.VAR_DECISION_RATIONALE, rationale == null ? "" : rationale);
        variables.put(GlossaryTermApprovalProcess.VAR_DECIDED_BY_MEMBERSHIP_ID, editor.getId().toString());
        variables.put(GlossaryTermApprovalProcess.VAR_SOURCE_TASK_ID, approveTask.id());

        try {
            engineClient.complete(approveTask.id(), variables);
        } catch (EngineException e) {
            throw engineUnavailable();
        }

        if (GlossaryDecisionService.DECISION_REJECT.equals(termDecision)) {
            DictionaryEntry fresh = dataManager.load(DictionaryEntry.class)
                    .id(entryId)
                    .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office"))
                    .one();
            glossaryDecisionService.applyDecision(
                    fresh,
                    null,
                    GlossaryDecisionService.DECISION_REJECT,
                    rationale,
                    editor,
                    approveTask.id());
        }

        try {
            systemAuthenticator.withSystem(() -> {
                taskProjection.reconcileProcessInstance(processInstanceId);
                return null;
            });
        } catch (EngineException e) {
            throw engineUnavailable();
        }

        DictionaryEntry updated = dataManager.load(DictionaryEntry.class)
                .id(entryId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office"))
                .one();
        return buildPanel(updated);
    }

    public GlossaryActionPanel buildPanel(DictionaryEntry entry) {
        GlossaryActionPanel panel = new GlossaryActionPanel();
        panel.setEntryId(entry.getId());
        panel.setStatus(DictionaryEntryStatus.fromValue(entry.getStatus().getId()));
        panel.setCurrentAction(null);

        UUID officeId = entry.getOffice().getId();
        boolean taskOpen = false;
        if (processStarter.hasActiveGlossaryProcess(officeId) && engineProperties.isEnabled()) {
            java.util.Optional<String> instanceId = findRunningGlossaryInstance(officeId, entry.getId());
            if (instanceId.isPresent()) {
                taskOpen = findOpenApproveTask(instanceId.get()) != null;
            }
        }

        List<GlossaryActionButton> buttons = new ArrayList<>();
        buttons.add(button(GlossaryPanelAction.APPROVE, LABEL_APPROVE, taskOpen));
        buttons.add(button(GlossaryPanelAction.REJECT, LABEL_REJECT, taskOpen));
        panel.setButtons(buttons);
        panel.setBlockers(new ArrayList<>());
        return panel;
    }

    private static GlossaryActionButton button(GlossaryPanelAction action, String label, boolean enabled) {
        GlossaryActionButton button = new GlossaryActionButton();
        button.setAction(action);
        button.setLabel(label);
        button.setEnabled(enabled);
        return button;
    }

    private java.util.Optional<String> findRunningGlossaryInstance(UUID officeId, UUID entryId) {
        String tenantId = officeId.toString();
        String businessKey = entryId.toString();
        return engineClient.findProcessInstances(tenantId, businessKey).stream()
                .filter(pi -> !pi.ended())
                .filter(pi -> GlossaryTermApprovalProcess.PROCESS_KEY.equals(
                        GlossaryTermApprovalProcessStarter.processKeyOf(pi)))
                .map(EngineProcessInstance::id)
                .findFirst();
    }

    @Nullable
    private EngineTask findOpenApproveTask(String processInstanceId) {
        List<EngineTask> tasks = engineClient.tasksOfProcessInstance(processInstanceId);
        return tasks.stream()
                .filter(t -> GlossaryTermApprovalProcess.TASK_APPROVE_TERM.equals(t.taskDefinitionKey()))
                .findFirst()
                .orElse(null);
    }

    private void claimIfFree(EngineTask task, String callerId) {
        if (task.assignee() == null) {
            try {
                engineClient.claim(task.id(), callerId);
            } catch (EngineConflictException e) {
                throw conflict("Another editor has already taken this approval task");
            }
        } else if (!task.assignee().equals(callerId)) {
            throw conflict("Another editor has already taken this approval task");
        }
    }

    private void requireEditor(UUID userId, UUID officeId) {
        try {
            membershipService.requireRole(userId, officeId, MembershipRole.EDITOR);
        } catch (org.springframework.security.access.AccessDeniedException denied) {
            if (!membershipService.isActiveMember(userId, officeId)) {
                throw noMembership();
            }
            throw roleRequired();
        }
    }

    private static String mapDecision(GlossaryPanelAction action) {
        return switch (action) {
            case APPROVE -> GlossaryDecisionService.DECISION_APPROVE;
            case REJECT -> GlossaryDecisionService.DECISION_REJECT;
        };
    }

    @Nullable
    private static String firstNonBlank(@Nullable String primary, @Nullable String secondary) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        if (secondary != null && !secondary.isBlank()) {
            return secondary;
        }
        return null;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Dictionary entry not found");
    }

    private ApiException noMembership() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorCode.NO_MEMBERSHIP,
                "No active membership in this office");
    }

    private ApiException roleRequired() {
        return new ApiException(HttpStatus.FORBIDDEN, ErrorCode.ROLE_REQUIRED,
                "Editor role is required for this action");
    }

    private static ApiException conflict(String detail) {
        return new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT, detail);
    }

    private static ApiException engineUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCode.ENGINE_UNAVAILABLE,
                "The process engine is unavailable, try again later");
    }
}