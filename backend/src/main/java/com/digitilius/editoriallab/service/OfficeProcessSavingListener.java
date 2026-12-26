// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.ProcessSubjectRegistry;
import com.digitilius.editoriallab.process.schedule.CronScheduleSupport;
import io.jmix.core.DataManager;
import io.jmix.core.EntityStates;
import io.jmix.core.event.EntitySavingEvent;
import io.jmix.core.validation.CustomValidationException;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Server-side business rules for {@link OfficeProcess} (admin UI and any save path).
 */
@Component("editlab_OfficeProcessSavingListener")
public class OfficeProcessSavingListener {

    private static final String IDX_OFFICE_KEY = "IDX_UNQ_EDITLAB_OFFICE_PROCESS_OFFICE_KEY";

    private final DataManager dataManager;
    private final EntityStates entityStates;

    public OfficeProcessSavingListener(DataManager dataManager, EntityStates entityStates) {
        this.dataManager = dataManager;
        this.entityStates = entityStates;
    }

    @EventListener
    public void onOfficeProcessSaving(EntitySavingEvent<OfficeProcess> event) {
        OfficeProcess entity = event.getEntity();
        entity.setIsDefault(entity.getIsDefault());
        entity.setActive(entity.getActive());

        validateRequiredFields(entity);
        validateKnownKeySubject(entity);
        validateScheduledCron(entity);
        validateCronAndTimeZone(entity);
        validateDefaultMustBeManual(entity);
        validateDuplicateOfficeKey(entity);
        resetLastTriggeredAtIfScheduleChanged(entity);
        clearOtherDefaults(entity, event);
    }

    private void validateRequiredFields(OfficeProcess entity) {
        if (resolveOfficeId(entity) == null) {
            throw new CustomValidationException("Укажите редакцию");
        }
        if (entity.getProcessKey() == null || entity.getProcessKey().isBlank()) {
            throw new CustomValidationException("Укажите ключ процесса");
        }
        if (entity.getSubjectType() == null) {
            throw new CustomValidationException("Укажите тип субъекта");
        }
        if (entity.getTriggerType() == null) {
            throw new CustomValidationException("Укажите тип запуска");
        }
    }

    private void validateKnownKeySubject(OfficeProcess entity) {
        String key = entity.getProcessKey().trim();
        WorkSubjectType expected = ProcessSubjectRegistry.subjectTypeOfProcessKey(key).orElse(null);
        if (expected != null && entity.getSubjectType() != expected) {
            throw new CustomValidationException(
                    "Для процесса «" + key + "» тип субъекта должен быть «" + expected.getId() + "»");
        }
    }

    private void validateScheduledCron(OfficeProcess entity) {
        if (entity.getTriggerType() != OfficeProcessTrigger.SCHEDULED) {
            return;
        }
        String cron = entity.getCron();
        if (cron == null || cron.isBlank()) {
            throw new CustomValidationException("Для запуска по расписанию укажите cron-выражение");
        }
    }

    private void validateCronAndTimeZone(OfficeProcess entity) {
        String cron = entity.getCron();
        if (cron != null && !cron.isBlank()) {
            try {
                CronScheduleSupport.parseCron(cron);
            } catch (CronScheduleSupport.InvalidCronException e) {
                throw new CustomValidationException("Некорректное cron-выражение: " + e.getMessage());
            }
        }
        String timeZone = entity.getTimeZone();
        if (timeZone != null && !timeZone.isBlank()) {
            try {
                CronScheduleSupport.resolveZone(timeZone);
            } catch (CronScheduleSupport.InvalidTimeZoneException e) {
                throw new CustomValidationException("Некорректный часовой пояс: " + e.getMessage());
            }
        }
    }

    private void resetLastTriggeredAtIfScheduleChanged(OfficeProcess entity) {
        if (entity.getId() == null || entityStates.isNew(entity)) {
            return;
        }
        OfficeProcess persisted = dataManager.load(OfficeProcess.class).id(entity.getId()).one();
        boolean cronChanged = !Objects.equals(normalizeOptional(entity.getCron()), normalizeOptional(persisted.getCron()));
        boolean tzChanged = !Objects.equals(normalizeOptional(entity.getTimeZone()),
                normalizeOptional(persisted.getTimeZone()));
        boolean triggerChanged = entity.getTriggerType() != persisted.getTriggerType();
        boolean activated = !Boolean.TRUE.equals(persisted.getActive()) && Boolean.TRUE.equals(entity.getActive());
        if (cronChanged || tzChanged || triggerChanged || activated) {
            entity.setLastTriggeredAt(null);
        }
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private void validateDefaultMustBeManual(OfficeProcess entity) {
        if (!Boolean.TRUE.equals(entity.getIsDefault())) {
            return;
        }
        if (entity.getTriggerType() != OfficeProcessTrigger.MANUAL) {
            throw new CustomValidationException(
                    "Процесс по умолчанию может быть только с ручным запуском (MANUAL)");
        }
    }

    private void validateDuplicateOfficeKey(OfficeProcess entity) {
        UUID officeId = resolveOfficeId(entity);
        if (officeId == null) {
            return;
        }
        String key = entity.getProcessKey().trim();
        entity.setProcessKey(key);
        Long count = dataManager.loadValue(
                        "select count(op) from editlab_OfficeProcess op "
                                + "where op.office.id = :officeId and op.processKey = :key "
                                + "and (:id is null or op.id <> :id)",
                        Long.class)
                .parameter("officeId", officeId)
                .parameter("key", key)
                .parameter("id", entity.getId())
                .one();
        if (count != null && count > 0) {
            throw new CustomValidationException(
                    "В этой редакции процесс с ключом «" + key + "» уже настроен");
        }
    }

    private void clearOtherDefaults(OfficeProcess entity, EntitySavingEvent<OfficeProcess> event) {
        if (!Boolean.TRUE.equals(entity.getIsDefault())) {
            return;
        }
        UUID officeId = resolveOfficeId(entity);
        if (officeId == null || entity.getSubjectType() == null) {
            return;
        }
        String subjectId = entity.getSubjectType().getId();
        UUID currentId = entity.getId();
        List<OfficeProcess> others = dataManager.load(OfficeProcess.class)
                .query("select op from editlab_OfficeProcess op where op.office.id = :officeId "
                        + "and op.subjectType = :subjectType and (:currentId is null or op.id <> :currentId)")
                .parameter("officeId", officeId)
                .parameter("subjectType", subjectId)
                .parameter("currentId", currentId)
                .list();
        for (OfficeProcess other : others) {
            if (Boolean.TRUE.equals(other.getIsDefault())) {
                other.setIsDefault(false);
                dataManager.save(other);
            }
        }
    }

    static boolean isOfficeProcessUniqueConstraint(String constraintName) {
        return Objects.equals(IDX_OFFICE_KEY, constraintName);
    }

    private UUID resolveOfficeId(OfficeProcess entity) {
        EditorialOffice currentOffice = entityStates.isLoaded(entity, "office") ? entity.getOffice() : null;
        if (currentOffice != null && currentOffice.getId() != null) {
            return currentOffice.getId();
        }
        if (entity.getId() != null) {
            UUID persistedOfficeId = dataManager.loadValue(
                            "select op.office.id from editlab_OfficeProcess op where op.id = :id",
                            UUID.class)
                    .parameter("id", entity.getId())
                    .optional()
                    .orElse(null);
            if (persistedOfficeId != null) {
                return persistedOfficeId;
            }
        }
        EditorialOffice office = entityStates.isLoaded(entity, "office") ? entity.getOffice() : null;
        if (office != null) {
            return office.getId();
        }
        return null;
    }
}