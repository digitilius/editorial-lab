// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.process.DigestCycleProcess;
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
@Table(name = "EDITLAB_DIGEST", indexes = {
        @Index(name = "IDX_EDITLAB_DIGEST_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_DIGEST_OFFICE_CREATED", columnList = "OFFICE_ID, CREATED_DATE"),
        @Index(name = "IDX_UNQ_EDITLAB_DIGEST_OFFICE_KEY_SLOT",
                columnList = "OFFICE_ID, PROCESS_KEY, SCHEDULED_SLOT",
                unique = true)
})
@Entity(name = "editlab_Digest")
public class Digest extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "PROCESS_KEY", nullable = false, length = 128)
    private String processKey = DigestCycleProcess.PROCESS_KEY;

    @Column(name = "PERIOD_START")
    private OffsetDateTime periodStart;

    @Column(name = "PERIOD_END")
    private OffsetDateTime periodEnd;

    @NotNull
    @Column(name = "STATUS", nullable = false, length = 50)
    private String status = DigestStatus.COLLECTING.getId();

    @Column(name = "PROCESS_INSTANCE_ID", length = 255)
    private String processInstanceId;

    @Column(name = "SCHEDULED_SLOT")
    private OffsetDateTime scheduledSlot;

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

    public OffsetDateTime getPeriodStart() {
        return periodStart;
    }

    public void setPeriodStart(OffsetDateTime periodStart) {
        this.periodStart = periodStart;
    }

    public OffsetDateTime getPeriodEnd() {
        return periodEnd;
    }

    public void setPeriodEnd(OffsetDateTime periodEnd) {
        this.periodEnd = periodEnd;
    }

    public DigestStatus getStatus() {
        return status == null ? null : DigestStatus.fromId(status);
    }

    public void setStatus(DigestStatus status) {
        this.status = status == null ? null : status.getId();
    }

    public String getProcessInstanceId() {
        return processInstanceId;
    }

    public void setProcessInstanceId(String processInstanceId) {
        this.processInstanceId = processInstanceId;
    }

    public OffsetDateTime getScheduledSlot() {
        return scheduledSlot;
    }

    public void setScheduledSlot(OffsetDateTime scheduledSlot) {
        this.scheduledSlot = scheduledSlot;
    }

    @InstanceName
    @DependsOnProperties({"office", "processKey", "status", "createdDate"})
    public String getInstanceName() {
        String officeLabel = office == null ? "?" : office.getName();
        return officeLabel + " · " + processKey + " · " + status;
    }
}