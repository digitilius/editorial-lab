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
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@JmixEntity
@Table(name = "EDITLAB_INVITE", indexes = {
        @Index(name = "IDX_UNQ_EDITLAB_INVITE_TOKEN", columnList = "TOKEN", unique = true)
})
@Entity(name = "editlab_Invite")
public class Invite extends BasicEntity {

    @Column(name = "TOKEN", nullable = false, length = 64)
    private String token;

    @Column(name = "LABEL", length = 255)
    private String label;

    @NotNull
    @Min(1)
    @Column(name = "MAX_USES", nullable = false)
    private Integer maxUses = 1;

    @NotNull
    @Column(name = "USED_COUNT", nullable = false)
    private Integer usedCount = 0;

    @Column(name = "EXPIRES_AT")
    private OffsetDateTime expiresAt;

    @DecimalMin("0")
    @Column(name = "MONTHLY_LIMIT_RUB", precision = 19, scale = 2)
    private BigDecimal monthlyLimitRub;

    @JoinColumn(name = "MODEL_CONNECTION_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private ModelConnection modelConnection;

    @Column(name = "DEFAULT_WORK_MODE", length = 16)
    private String defaultWorkMode;

    @Column(name = "ACTIVE")
    private Boolean active = true;

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public Integer getMaxUses() {
        return maxUses;
    }

    public void setMaxUses(Integer maxUses) {
        this.maxUses = maxUses;
    }

    public Integer getUsedCount() {
        return usedCount;
    }

    public void setUsedCount(Integer usedCount) {
        this.usedCount = usedCount;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public BigDecimal getMonthlyLimitRub() {
        return monthlyLimitRub;
    }

    public void setMonthlyLimitRub(BigDecimal monthlyLimitRub) {
        this.monthlyLimitRub = monthlyLimitRub;
    }

    public ModelConnection getModelConnection() {
        return modelConnection;
    }

    public void setModelConnection(ModelConnection modelConnection) {
        this.modelConnection = modelConnection;
    }

    public WorkMode getDefaultWorkMode() {
        return WorkMode.fromId(defaultWorkMode);
    }

    public void setDefaultWorkMode(WorkMode defaultWorkMode) {
        this.defaultWorkMode = defaultWorkMode == null ? null : defaultWorkMode.getId();
    }

    public Boolean getActive() {
        return active == null ? true : active;
    }

    public void setActive(Boolean active) {
        this.active = active == null ? true : active;
    }

    @InstanceName
    @DependsOnProperties({"label", "token"})
    public String getInstanceName() {
        if (label != null && !label.isBlank()) {
            return label;
        }
        if (token != null && token.length() >= 6) {
            return token.substring(0, 6) + "…";
        }
        if (token != null && !token.isEmpty()) {
            return token + "…";
        }
        return "";
    }
}