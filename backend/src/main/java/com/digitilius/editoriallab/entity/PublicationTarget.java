// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.annotation.Secret;
import io.jmix.core.entity.annotation.SystemLevel;
import io.jmix.core.metamodel.annotation.DependsOnProperties;
import io.jmix.core.metamodel.annotation.InstanceName;
import io.jmix.core.metamodel.annotation.JmixEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

@JmixEntity
@Table(name = "EDITLAB_PUBLICATION_TARGET", indexes = {
        @Index(name = "IDX_EDITLAB_PUBLICATION_TARGET_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_EDITLAB_PUBLICATION_TARGET_OFFICE_KEY_UNQ", columnList = "OFFICE_ID, TARGET_KEY",
                unique = true)
})
@Entity(name = "editlab_PublicationTarget")
public class PublicationTarget extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "ADAPTER_TYPE", nullable = false, length = 50)
    private String adapterType;

    @NotNull
    @Column(name = "TARGET_KEY", nullable = false, length = 128)
    private String targetKey;

    @NotNull
    @Column(name = "ENDPOINT", nullable = false, length = 2048)
    private String endpoint;

    @Secret
    @SystemLevel
    @Lob
    @Column(name = "CREDENTIALS_ENCRYPTED")
    private String credentialsEncrypted;

    @Column(name = "ACTIVE")
    private Boolean active = true;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public String getAdapterType() {
        return adapterType;
    }

    public void setAdapterType(String adapterType) {
        this.adapterType = adapterType;
    }

    public String getTargetKey() {
        return targetKey;
    }

    public void setTargetKey(String targetKey) {
        this.targetKey = targetKey;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getCredentialsEncrypted() {
        return credentialsEncrypted;
    }

    public void setCredentialsEncrypted(String credentialsEncrypted) {
        this.credentialsEncrypted = credentialsEncrypted;
    }

    public Boolean getActive() {
        return active == null ? true : active;
    }

    public void setActive(Boolean active) {
        this.active = active == null ? true : active;
    }

    @InstanceName
    @DependsOnProperties({"targetKey", "adapterType"})
    public String getInstanceName() {
        return targetKey + " (" + adapterType + ")";
    }
}