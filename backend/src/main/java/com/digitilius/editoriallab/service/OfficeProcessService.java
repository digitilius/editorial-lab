// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.ArticleCycleProcess;
import io.jmix.core.DataManager;
import io.jmix.core.event.EntityChangedEvent;
import io.jmix.data.exception.UniqueConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.lang.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service("editlab_OfficeProcessService")
public class OfficeProcessService {

    private static final Logger log = LoggerFactory.getLogger(OfficeProcessService.class);

    private final DataManager dataManager;

    public OfficeProcessService(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    @EventListener
    public void onEditorialOfficeChanged(EntityChangedEvent<EditorialOffice> event) {
        if (event.getType() != EntityChangedEvent.Type.CREATED) {
            return;
        }
        UUID officeId = (UUID) event.getEntityId().getValue();
        EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();
        ensureDefaultArticleProcess(office);
    }

    public void ensureDefaultArticleProcess(EditorialOffice office) {
        if (office == null || office.getId() == null) {
            return;
        }
        long existing = dataManager.loadValue(
                        "select count(op) from editlab_OfficeProcess op "
                                + "where op.office.id = :officeId and op.processKey = :key",
                        Long.class)
                .parameter("officeId", office.getId())
                .parameter("key", ArticleCycleProcess.PROCESS_KEY)
                .one();
        if (existing > 0) {
            return;
        }
        OfficeProcess row = dataManager.create(OfficeProcess.class);
        row.setOffice(office);
        row.setProcessKey(ArticleCycleProcess.PROCESS_KEY);
        row.setSubjectType(WorkSubjectType.ARTICLE);
        row.setTriggerType(OfficeProcessTrigger.MANUAL);
        row.setIsDefault(true);
        row.setActive(true);
        try {
            dataManager.save(row);
        } catch (RuntimeException e) {
            if (isUniqueOfficeKeyViolation(e)) {
                log.debug("Default article process already exists for office {}", office.getId());
                return;
            }
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public List<EditorialOffice> findActiveOfficesUsingProcessKey(String processKey) {
        return dataManager.load(EditorialOffice.class)
                .query("select distinct op.office from editlab_OfficeProcess op "
                        + "where op.processKey = :key "
                        + "and (op.active is null or op.active = true) "
                        + "and op.office.status = :activeStatus")
                .parameter("key", processKey)
                .parameter("activeStatus", EditorialOfficeStatus.ACTIVE.getId())
                .list();
    }

    @Transactional(readOnly = true)
    public Set<String> findDistinctActiveProcessKeys(UUID officeId) {
        List<String> keys = dataManager.loadValue(
                        "select distinct op.processKey from editlab_OfficeProcess op "
                                + "where op.office.id = :officeId "
                                + "and (op.active is null or op.active = true)",
                        String.class)
                .parameter("officeId", officeId)
                .list();
        return new LinkedHashSet<>(keys);
    }

    @Transactional(readOnly = true)
    public Optional<WorkSubjectType> subjectTypeForOfficeAndProcessKey(UUID officeId,
                                                                     @Nullable String processDefinitionKey) {
        if (officeId == null || processDefinitionKey == null || processDefinitionKey.isBlank()) {
            return Optional.empty();
        }
        return dataManager.load(OfficeProcess.class)
                .query("select op from editlab_OfficeProcess op where op.office.id = :officeId "
                        + "and op.processKey = :key and (op.active is null or op.active = true)")
                .parameter("officeId", officeId)
                .parameter("key", processDefinitionKey.trim())
                .optional()
                .map(OfficeProcess::getSubjectType);
    }

    private static boolean isUniqueOfficeKeyViolation(RuntimeException exception) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof UniqueConstraintViolationException violation) {
                return OfficeProcessSavingListener.isOfficeProcessUniqueConstraint(violation.getConstraintName());
            }
            current = current.getCause();
        }
        return false;
    }
}