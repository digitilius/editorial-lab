// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.annotation.DependsOnProperties;
import io.jmix.core.metamodel.annotation.InstanceName;
import io.jmix.core.metamodel.annotation.JmixEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;

@JmixEntity
@Table(name = "EDITLAB_OFFICE_PROCESS", indexes = {
        @Index(name = "IDX_UNQ_EDITLAB_OFFICE_PROCESS_OFFICE_KEY", columnList = "OFFICE_ID, PROCESS_KEY", unique = true),
        @Index(name = "IDX_EDITLAB_OFFICE_PROCESS_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_OFFICE_PROCESS_OFFICE_SUBJECT", columnList = "OFFICE_ID, SUBJECT_TYPE")
})
@Entity(name = "editlab_OfficeProcess")
public class OfficeProcess extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "PROCESS_KEY", nullable = false, length = 128)
    private String processKey;

    @NotNull
    @Column(name = "SUBJECT_TYPE", nullable = false, length = 50)
    private String subjectType;

    @NotNull
    @Column(name = "TRIGGER_TYPE", nullable = false, length = 50)
    private String triggerType;

    @Column(name = "CRON", length = 128)
    private String cron;

    @Column(name = "TIME_ZONE", length = 64)
    private String timeZone;

    @Column(name = "IS_DEFAULT")
    private Boolean isDefault = false;

    @Column(name = "ACTIVE")
    private Boolean active = true;

    @Column(name = "LAST_TRIGGERED_AT")
    private OffsetDateTime lastTriggeredAt;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public String getProcessKey() {
        return processKey;
    }

    public void setProcessKey(String processKey) {
        this.processKey = processKey;
    }

    public WorkSubjectType getSubjectType() {
        return subjectType == null ? null : WorkSubjectType.fromId(subjectType);
    }

    public void setSubjectType(WorkSubjectType subjectType) {
        this.subjectType = subjectType == null ? null : subjectType.getId();
    }

    public OfficeProcessTrigger getTriggerType() {
        return triggerType == null ? null : OfficeProcessTrigger.fromId(triggerType);
    }

    public void setTriggerType(OfficeProcessTrigger triggerType) {
        this.triggerType = triggerType == null ? null : triggerType.getId();
    }

    public String getCron() {
        return cron;
    }

    public void setCron(String cron) {
        this.cron = cron;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public void setTimeZone(String timeZone) {
        this.timeZone = timeZone;
    }

    public Boolean getIsDefault() {
        return isDefault == null ? false : isDefault;
    }

    public void setIsDefault(Boolean isDefault) {
        this.isDefault = isDefault == null ? false : isDefault;
    }

    public Boolean getActive() {
        return active == null ? true : active;
    }

    public void setActive(Boolean active) {
        this.active = active == null ? true : active;
    }

    public OffsetDateTime getLastTriggeredAt() {
        return lastTriggeredAt;
    }

    public void setLastTriggeredAt(OffsetDateTime lastTriggeredAt) {
        this.lastTriggeredAt = lastTriggeredAt;
    }

    @InstanceName
    @DependsOnProperties({"processKey", "subjectType"})
    public String getInstanceName() {
        return processKey + " · " + subjectType;
    }
}