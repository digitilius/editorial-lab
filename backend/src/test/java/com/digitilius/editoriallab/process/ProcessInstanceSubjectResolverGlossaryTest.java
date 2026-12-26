// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class ProcessInstanceSubjectResolverGlossaryTest {

    @Autowired
    ProcessInstanceSubjectResolver resolver;

    @Autowired
    DataManager dataManager;

    @MockitoBean
    EngineClient engineClient;

    EditorialOffice office;
    EditorialOffice otherOffice;
    DictionaryEntry entry;

    @AfterEach
    void cleanup() {
        if (entry != null) {
            dataManager.remove(entry);
            dataManager.remove(entry.getDictionary());
        }
        if (office != null) {
            dataManager.remove(office);
        }
        if (otherOffice != null) {
            dataManager.remove(otherOffice);
        }
    }

    @BeforeEach
    void mockEngine() {
        when(engineClient.getProcessInstance(anyString())).thenReturn(Optional.empty());
        when(engineClient.getHistoricProcessInstance(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void resolvesGlossaryEntryInSameOffice() {
        office = createOffice("glossary-resolve");
        OfficeProcess officeProcess = dataManager.create(OfficeProcess.class);
        officeProcess.setOffice(office);
        officeProcess.setProcessKey(GlossaryTermApprovalProcess.PROCESS_KEY);
        officeProcess.setSubjectType(WorkSubjectType.GLOSSARY_ENTRY);
        officeProcess.setTriggerType(OfficeProcessTrigger.MANUAL);
        officeProcess.setActive(true);
        dataManager.save(officeProcess);
        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary.setName("G");
        dictionary = dataManager.save(dictionary);
        entry = dataManager.create(DictionaryEntry.class);
        entry.setDictionary(dictionary);
        entry.setOffice(office);
        entry.setTerm("t");
        entry = dataManager.save(entry);

        when(engineClient.getProcessInstance("pi-1")).thenReturn(Optional.of(new EngineProcessInstance(
                "pi-1",
                entry.getId().toString(),
                office.getId().toString(),
                null,
                GlossaryTermApprovalProcess.PROCESS_KEY,
                false)));

        Optional<WorkSubjectRef> ref = resolver.resolve(
                "pi-1", entry.getId().toString(), office.getId().toString());
        assertThat(ref).isPresent();
        assertThat(ref.get().subjectType()).isEqualTo(WorkSubjectType.GLOSSARY_ENTRY);
        assertThat(ref.get().subjectId()).isEqualTo(entry.getId());
    }

    @Test
    void wrongOfficeReturnsEmpty() {
        office = createOffice("glossary-own");
        otherOffice = createOffice("glossary-other");
        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary.setName("G");
        dictionary = dataManager.save(dictionary);
        entry = dataManager.create(DictionaryEntry.class);
        entry.setDictionary(dictionary);
        entry.setOffice(office);
        entry.setTerm("t");
        entry = dataManager.save(entry);

        OfficeProcess officeProcess = dataManager.create(OfficeProcess.class);
        officeProcess.setOffice(otherOffice);
        officeProcess.setProcessKey(GlossaryTermApprovalProcess.PROCESS_KEY);
        officeProcess.setSubjectType(WorkSubjectType.GLOSSARY_ENTRY);
        officeProcess.setTriggerType(OfficeProcessTrigger.MANUAL);
        officeProcess.setActive(true);
        dataManager.save(officeProcess);

        when(engineClient.getProcessInstance("pi-2")).thenReturn(Optional.of(new EngineProcessInstance(
                "pi-2",
                entry.getId().toString(),
                otherOffice.getId().toString(),
                null,
                GlossaryTermApprovalProcess.PROCESS_KEY,
                false)));

        Optional<WorkSubjectRef> ref = resolver.resolve(
                "pi-2", entry.getId().toString(), otherOffice.getId().toString());
        assertThat(ref).isEmpty();
    }

    private EditorialOffice createOffice(String slug) {
        EditorialOffice o = dataManager.create(EditorialOffice.class);
        o.setName(slug);
        o.setSlug(slug + "-" + System.nanoTime());
        return dataManager.save(o);
    }
}