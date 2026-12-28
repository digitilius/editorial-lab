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
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;

@JmixEntity
@Table(name = "EDITLAB_EDITORIAL_OFFICE", indexes = {
        @Index(name = "IDX_UNQ_EDITLAB_EDITORIAL_OFFICE_SLUG", columnList = "SLUG", unique = true)
})
@Entity(name = "editlab_EditorialOffice")
public class EditorialOffice extends BasicEntity {
    @InstanceName
    @Column(name = "NAME", length = 255)
    private String name;

    @NotBlank
    @Pattern(regexp = "^[a-z0-9-]+$")
    @Column(name = "SLUG", nullable = false, length = 64)
    private String slug;

    @NotNull
    @Column(name = "STATUS", nullable = false)
    private Integer status = EditorialOfficeStatus.ACTIVE.getId();

    @DecimalMin("0")
    @Column(name = "MONTHLY_LIMIT_RUB", precision = 19, scale = 2)
    private BigDecimal monthlyLimitRub;

    @Column(name = "WORK_MODE", length = 16)
    private String workMode;

    @JoinColumn(name = "DEMO_ARTICLE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Article demoArticle;

    @JoinColumn(name = "CREATED_FROM_INVITE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Invite createdFromInvite;

    public BigDecimal getMonthlyLimitRub() {
        return monthlyLimitRub;
    }

    public void setMonthlyLimitRub(BigDecimal monthlyLimitRub) {
        this.monthlyLimitRub = monthlyLimitRub;
    }

    public EditorialOfficeStatus getStatus() {
        return status == null ? null : EditorialOfficeStatus.fromId(status);
    }

    public void setStatus(EditorialOfficeStatus status) {
        this.status = status == null ? null : status.getId();
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public WorkMode getWorkMode() {
        return WorkMode.fromId(workMode);
    }

    public void setWorkMode(WorkMode workMode) {
        this.workMode = workMode == null ? null : workMode.getId();
    }

    public WorkMode getEffectiveWorkMode() {
        return workMode == null ? WorkMode.TEAM : WorkMode.fromId(workMode);
    }

    public Article getDemoArticle() {
        return demoArticle;
    }

    public void setDemoArticle(Article demoArticle) {
        this.demoArticle = demoArticle;
    }

    public Invite getCreatedFromInvite() {
        return createdFromInvite;
    }

    public void setCreatedFromInvite(Invite createdFromInvite) {
        this.createdFromInvite = createdFromInvite;
    }

}
