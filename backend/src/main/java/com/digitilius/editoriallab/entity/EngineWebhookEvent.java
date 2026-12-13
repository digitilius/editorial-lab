// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.annotation.InstanceName;
import io.jmix.core.metamodel.annotation.JmixEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;

/**
 * A processed engine webhook. The unique {@code eventId} makes delivery idempotent: a repeated event
 * is acknowledged without processing it again. Written by the system only.
 */
@JmixEntity
@Table(name = "EDITLAB_ENGINE_WEBHOOK_EVENT", uniqueConstraints = {
        @UniqueConstraint(name = "IDX_EDITLAB_ENGINE_WEBHOOK_EVENT_UNQ", columnNames = "EVENT_ID")
})
@Entity(name = "editlab_EngineWebhookEvent")
public class EngineWebhookEvent extends BasicEntity {

    @InstanceName
    @NotNull
    @Column(name = "EVENT_ID", nullable = false, length = 64)
    private String eventId;

    @Column(name = "EVENT_TYPE", length = 50)
    private String eventType;

    @Column(name = "TASK_ID", length = 64)
    private String taskId;

    @Column(name = "PROCESS_INSTANCE_ID", length = 64)
    private String processInstanceId;

    @Column(name = "TENANT_ID", length = 64)
    private String tenantId;

    @NotNull
    @Column(name = "RECEIVED_AT", nullable = false)
    private OffsetDateTime receivedAt;

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getProcessInstanceId() {
        return processInstanceId;
    }

    public void setProcessInstanceId(String processInstanceId) {
        this.processInstanceId = processInstanceId;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public OffsetDateTime getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(OffsetDateTime receivedAt) {
        this.receivedAt = receivedAt;
    }
}
