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

@JmixEntity
@Table(name = "EDITLAB_PROCESS_DEFINITION", indexes = {
        @Index(name = "IDX_UNQ_EDITLAB_PROCESS_DEFINITION_KEY", columnList = "PROCESS_KEY", unique = true),
        @Index(name = "IDX_EDITLAB_PROCESS_DEFINITION_DEPLOYED_VERSION", columnList = "DEPLOYED_VERSION_ID")
})
@Entity(name = "editlab_ProcessDefinition")
public class ProcessDefinition extends BasicEntity {

    @NotNull
    @Column(name = "PROCESS_KEY", nullable = false, length = 128)
    private String key;

    @NotNull
    @Column(name = "NAME", nullable = false, length = 255)
    private String name;

    @JoinColumn(name = "DEPLOYED_VERSION_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private ProcessVersion deployedVersion;

    @InstanceName
    @DependsOnProperties({"key", "name"})
    public String getDisplayName() {
        if (key != null && !key.isBlank()) {
            return key;
        }
        return name;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public ProcessVersion getDeployedVersion() {
        return deployedVersion;
    }

    public void setDeployedVersion(ProcessVersion deployedVersion) {
        this.deployedVersion = deployedVersion;
    }
}