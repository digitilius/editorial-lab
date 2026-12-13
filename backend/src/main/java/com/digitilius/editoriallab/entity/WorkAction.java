// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.annotation.InstanceName;
import io.jmix.core.metamodel.annotation.JmixEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;

/**
 * Projection of an engine user task: what a member has to do on an article. The core keeps it in sync
 * with the engine (webhooks, polling and its own actions); the engine task stays the source of truth.
 */
@JmixEntity
@Table(name = "EDITLAB_WORK_ACTION", indexes = {
        @Index(name = "IDX_EDITLAB_WORK_ACTION_ARTICLE", columnList = "ARTICLE_ID"),
        @Index(name = "IDX_EDITLAB_WORK_ACTION_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_WORK_ACTION_MEMBERSHIP", columnList = "MEMBERSHIP_ID")
}, uniqueConstraints = {
        @UniqueConstraint(name = "IDX_EDITLAB_WORK_ACTION_TASK_UNQ", columnNames = "TASK_ID")
})
@Entity(name = "editlab_WorkAction")
public class WorkAction extends BasicEntity {

    @NotNull
    @JoinColumn(name = "ARTICLE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Article article;

    /** Own copy of the article office for row-level isolation; kept equal to {@code article.office}. */
    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    /** Assignee of the task; empty while the task waits in the editor pool. */
    @JoinColumn(name = "MEMBERSHIP_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Membership membership;

    @NotNull
    @Column(name = "ACTION_TYPE", nullable = false, length = 50)
    private String actionType;

    @NotNull
    @Column(name = "TASK_ID", nullable = false, length = 64)
    private String taskId;

    @Column(name = "TASK_DEFINITION_KEY")
    private String taskDefinitionKey;

    @NotNull
    @Column(name = "STATUS", nullable = false)
    private Integer status;

    /** When the engine created the task. */
    @NotNull
    @Column(name = "CREATED_AT", nullable = false)
    private OffsetDateTime createdAt;

    /** When the core saw the task completed. */
    @Column(name = "CLOSED_AT")
    private OffsetDateTime closedAt;

    public Article getArticle() {
        return article;
    }

    public void setArticle(Article article) {
        this.article = article;
    }

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public Membership getMembership() {
        return membership;
    }

    public void setMembership(Membership membership) {
        this.membership = membership;
    }

    @InstanceName
    public WorkActionType getActionType() {
        return actionType == null ? null : WorkActionType.fromId(actionType);
    }

    public void setActionType(WorkActionType actionType) {
        this.actionType = actionType == null ? null : actionType.getId();
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getTaskDefinitionKey() {
        return taskDefinitionKey;
    }

    public void setTaskDefinitionKey(String taskDefinitionKey) {
        this.taskDefinitionKey = taskDefinitionKey;
    }

    public WorkActionStatus getStatus() {
        return status == null ? null : WorkActionStatus.fromId(status);
    }

    public void setStatus(WorkActionStatus status) {
        this.status = status == null ? null : status.getId();
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(OffsetDateTime closedAt) {
        this.closedAt = closedAt;
    }
}
