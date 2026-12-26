// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.api.generated.model.ActionRequest;
import com.digitilius.editoriallab.api.generated.model.GlossaryActionPanel;
import com.digitilius.editoriallab.api.generated.model.GlossaryPanelAction;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.GlossaryDecision;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.WorkActionStatus;
import com.digitilius.editoriallab.entity.WorkActionType;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.worker.EngineExternalJobTestDriver;
import com.digitilius.editoriallab.test_support.Await;
import io.jmix.core.FetchPlan;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Real Flowable execution of glossaryTermApproval: approve through stApply, and reject. */
@Timeout(180)
@TestPropertySource(
        properties = {
            "editorial.engine.worker.enabled=true",
            "editorial.engine.worker.poll-interval=PT1H"
        })
class GlossaryTermApprovalEngineIntegrationTest extends AbstractEngineIntegrationTest {

    @Autowired
    GlossaryTermApprovalProcessStarter glossaryStarter;

    @Autowired
    GlossaryEntryActionService glossaryEntryActionService;

    @Autowired
    ProcessDeployer processDeployer;

    @Autowired
    ApplicationContext applicationContext;

    @Test
    void approveCompletesThroughGlossaryApplyAndWritesJournal() {
        attachGlossaryProcess();
        DictionaryEntry entry = pendingEntry("Workflow engine");

        String processInstanceId = glossaryStarter.startIfNeeded(entry.getId()).orElseThrow();
        assertThat(glossaryStarter.startIfNeeded(entry.getId())).contains(processInstanceId);
        taskProjection.reconcileProcessInstance(processInstanceId);

        Await.until(() -> openGlossaryActions(entry.getId()).stream()
                        .anyMatch(a -> a.getActionType() == WorkActionType.GLOSSARY_REVIEW
                                && a.getSubjectType() == WorkSubjectType.GLOSSARY_ENTRY),
                Duration.ofSeconds(30), Duration.ofMillis(200), "glossary_review action not projected");

        ActionRequest request = new ActionRequest();
        request.setReason("Approved synthetic term");
        GlossaryActionPanel panel = glossaryEntryActionService.perform(
                entry.getId(), GlossaryPanelAction.APPROVE, request, editor.getId());
        assertThat(panel.getEntryId()).isEqualTo(entry.getId());

        // The scheduled worker is disabled in tests; drive glossary.apply (stApply) explicitly.
        Await.until(() -> {
                    EngineExternalJobTestDriver.pollOnce(applicationContext);
                    return reloadEntry(entry).getStatus() == DictionaryEntryStatus.APPROVED;
                },
                Duration.ofSeconds(60), Duration.ofMillis(300), "entry not approved by glossary.apply");

        List<GlossaryDecision> decisions = decisions(entry.getId());
        assertThat(decisions).hasSize(1);
        GlossaryDecision decision = decisions.getFirst();
        assertThat(decision.getDecision()).isEqualTo("approve");
        assertThat(decision.getRationale()).isEqualTo("Approved synthetic term");
        assertThat(decision.getDecidedBy()).isNotNull();
        assertThat(decision.getDecidedBy().getId()).isEqualTo(editorMembership.getId());
        assertThat(decision.getSourceTaskId()).isNotBlank();
        assertThat(engineClient.findProcessInstances(tenant(), entry.getId().toString())).isEmpty();
    }

    @Test
    void rejectEndsRejectedAndArchivesEntryWithJournal() {
        attachGlossaryProcess();
        DictionaryEntry entry = pendingEntry("Rejected synthetic term");

        String processInstanceId = glossaryStarter.startIfNeeded(entry.getId()).orElseThrow();

        ActionRequest request = new ActionRequest();
        request.setComment("Not used in this office");
        glossaryEntryActionService.perform(entry.getId(), GlossaryPanelAction.REJECT, request, editor.getId());

        assertThat(reloadEntry(entry).getStatus()).isEqualTo(DictionaryEntryStatus.ARCHIVED);
        List<GlossaryDecision> decisions = decisions(entry.getId());
        assertThat(decisions).hasSize(1);
        assertThat(decisions.getFirst().getDecision()).isEqualTo("reject");
        assertThat(decisions.getFirst().getRationale()).isEqualTo("Not used in this office");
        assertThat(decisions.getFirst().getSourceTaskId()).isNotBlank();
        assertThat(engineClient.findProcessInstances(tenant(), entry.getId().toString())).isEmpty();
        assertThat(processInstanceId).isNotBlank();
    }

    private void attachGlossaryProcess() {
        OfficeProcess officeProcess = dataManager.create(OfficeProcess.class);
        officeProcess.setOffice(office);
        officeProcess.setProcessKey(GlossaryTermApprovalProcess.PROCESS_KEY);
        officeProcess.setSubjectType(WorkSubjectType.GLOSSARY_ENTRY);
        officeProcess.setTriggerType(OfficeProcessTrigger.MANUAL);
        officeProcess.setActive(true);
        toRemove.add(dataManager.save(officeProcess));
        processDeployer.ensureDeployed(office.getId());
    }

    private DictionaryEntry pendingEntry(String term) {
        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary.setName("Glossary " + System.nanoTime());
        dictionary = dataManager.save(dictionary);
        DictionaryEntry entry = dataManager.create(DictionaryEntry.class);
        entry.setDictionary(dictionary);
        entry.setOffice(office);
        entry.setTerm(term);
        entry.setStatus(DictionaryEntryStatus.PENDING_REVIEW);
        entry = dataManager.save(entry);
        toRemove.add(entry);
        toRemove.add(dictionary);
        return entry;
    }

    private DictionaryEntry reloadEntry(DictionaryEntry entry) {
        return systemAuthenticator.withSystem(() -> dataManager.load(DictionaryEntry.class).id(entry.getId()).one());
    }

    private List<GlossaryDecision> decisions(UUID entryId) {
        return systemAuthenticator.withSystem(() -> dataManager.load(GlossaryDecision.class)
                .query("select d from editlab_GlossaryDecision d where d.entry.id = :id")
                .parameter("id", entryId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("decidedBy", FetchPlan.BASE))
                .list());
    }

    private List<WorkAction> openGlossaryActions(UUID entryId) {
        return systemAuthenticator.withSystem(() -> dataManager.load(WorkAction.class)
                .query("select a from editlab_WorkAction a where a.subjectId = :id and a.status = :open")
                .parameter("id", entryId)
                .parameter("open", WorkActionStatus.OPEN.getId())
                .list());
    }
}
