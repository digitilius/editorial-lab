// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.validation.CustomValidationException;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OfficeProcessServiceIntegrationTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    OfficeProcessService officeProcessService;

    private final List<UUID> officesToRemove = new ArrayList<>();
    private final List<UUID> processesToRemove = new ArrayList<>();

    @AfterEach
    void cleanup() {
        if (!processesToRemove.isEmpty() || !officesToRemove.isEmpty()) {
            var removeContext = new io.jmix.core.SaveContext()
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
            for (UUID processId : processesToRemove) {
                dataManager.load(OfficeProcess.class).id(processId).optional().ifPresent(removeContext::removing);
            }
            for (UUID officeId : officesToRemove) {
                dataManager.load(OfficeProcess.class)
                        .query("select op from editlab_OfficeProcess op where op.office.id = :id")
                        .parameter("id", officeId)
                        .list()
                        .forEach(removeContext::removing);
                dataManager.load(EditorialOffice.class).id(officeId).optional().ifPresent(removeContext::removing);
            }
            dataManager.save(removeContext);
            processesToRemove.clear();
            officesToRemove.clear();
        }
    }

    @Test
    void migratedOfficesHaveMvpArticleCycleBackfill() {
        List<EditorialOffice> offices = dataManager.load(EditorialOffice.class).all().list();
        assertThat(offices).isNotEmpty();
        for (EditorialOffice office : offices) {
            List<OfficeProcess> rows = dataManager.load(OfficeProcess.class)
                    .query("select op from editlab_OfficeProcess op where op.office.id = :id")
                    .parameter("id", office.getId())
                    .list();
            assertThat(rows)
                    .anyMatch(op -> ArticleCycleProcess.PROCESS_KEY.equals(op.getProcessKey())
                            && op.getSubjectType() == WorkSubjectType.ARTICLE
                            && Boolean.TRUE.equals(op.getIsDefault())
                            && Boolean.TRUE.equals(op.getActive()));
        }
    }

    @Test
    void newOfficeGetsDefaultMvpArticleProcess() {
        EditorialOffice office = createOffice("op-new-office");
        List<OfficeProcess> rows = dataManager.load(OfficeProcess.class)
                .query("select op from editlab_OfficeProcess op where op.office.id = :id")
                .parameter("id", office.getId())
                .list();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getProcessKey()).isEqualTo(ArticleCycleProcess.PROCESS_KEY);
        assertThat(rows.getFirst().getIsDefault()).isTrue();
    }

    @Test
    void switchingDefaultClearsPreviousDefaultForSubjectType() {
        EditorialOffice office = createOffice("op-default-switch");
        OfficeProcess digest = createProcess(office, DigestCycleProcess.PROCESS_KEY, WorkSubjectType.DIGEST, false);
        OfficeProcess digestDefault = createProcess(
                office, "digestAlt", WorkSubjectType.DIGEST, true);
        digestDefault.setTriggerType(OfficeProcessTrigger.MANUAL);
        dataManager.save(digestDefault);

        digestDefault = dataManager.load(OfficeProcess.class).id(digestDefault.getId()).one();
        digest = dataManager.load(OfficeProcess.class).id(digest.getId()).one();
        assertThat(digestDefault.getIsDefault()).isTrue();
        assertThat(digest.getIsDefault()).isFalse();
    }

    @Test
    void defaultMustBeManualRejected() {
        EditorialOffice office = createOffice("op-default-manual");
        OfficeProcess row = dataManager.create(OfficeProcess.class);
        row.setOffice(office);
        row.setProcessKey(DigestCycleProcess.PROCESS_KEY);
        row.setSubjectType(WorkSubjectType.DIGEST);
        row.setTriggerType(OfficeProcessTrigger.SCHEDULED);
        row.setCron("0 0 * * *");
        row.setIsDefault(true);
        row.setActive(true);
        assertThatThrownBy(() -> dataManager.save(row))
                .isInstanceOf(CustomValidationException.class)
                .hasMessageContaining("ручным");
    }

    @Test
    void duplicateOfficeProcessKeyRejected() {
        EditorialOffice office = createOffice("op-dup-key");
        OfficeProcess first = createProcess(office, "customProc", WorkSubjectType.ARTICLE, false);
        processesToRemove.add(first.getId());

        OfficeProcess duplicate = dataManager.create(OfficeProcess.class);
        duplicate.setOffice(office);
        duplicate.setProcessKey("customProc");
        duplicate.setSubjectType(WorkSubjectType.ARTICLE);
        duplicate.setTriggerType(OfficeProcessTrigger.MANUAL);
        assertThatThrownBy(() -> dataManager.save(duplicate))
                .isInstanceOf(CustomValidationException.class)
                .hasMessageContaining("customProc");
    }

    @Test
    void ensureDefaultArticleProcessIsIdempotent() {
        EditorialOffice office = createOffice("op-ensure-idempotent");
        officeProcessService.ensureDefaultArticleProcess(office);
        long count = dataManager.loadValue(
                        "select count(op) from editlab_OfficeProcess op where op.office.id = :id",
                        Long.class)
                .parameter("id", office.getId())
                .one();
        assertThat(count).isEqualTo(1L);
    }

    private OfficeProcess createProcess(
            EditorialOffice office, String key, WorkSubjectType subjectType, boolean isDefault) {
        OfficeProcess row = dataManager.create(OfficeProcess.class);
        row.setOffice(office);
        row.setProcessKey(key);
        row.setSubjectType(subjectType);
        row.setTriggerType(OfficeProcessTrigger.MANUAL);
        row.setIsDefault(isDefault);
        row.setActive(true);
        row = dataManager.save(row);
        processesToRemove.add(row.getId());
        return row;
    }

    private EditorialOffice createOffice(String slugSuffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Office " + slugSuffix);
        office.setSlug("op-it-" + slugSuffix + "-" + System.nanoTime());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office = dataManager.save(office);
        officesToRemove.add(office.getId());
        return office;
    }

}