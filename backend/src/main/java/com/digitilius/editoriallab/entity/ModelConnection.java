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
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import online.digitilius.llmconnection.entity.LlmConnection;

/**
 * Host-side binding of an add-on {@link LlmConnection} to an editorial office or the platform.
 * Platform rows use {@code office == null}; the isolation row-level role does not expose them to
 * office-scoped users (admins without isolation see them).
 */
@JmixEntity
@Table(name = "EDITLAB_MODEL_CONNECTION", indexes = {
        @Index(name = "IDX_EDITLAB_MODEL_CONNECTION_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_UNQ_EDITLAB_MODEL_CONNECTION_LLM_CONNECTION",
                columnList = "LLM_CONNECTION_ID", unique = true)
})
@Entity(name = "editlab_ModelConnection")
public class ModelConnection extends BasicEntity {

    @JoinColumn(name = "OFFICE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private EditorialOffice office;

    @NotNull
    @JoinColumn(name = "LLM_CONNECTION_ID", nullable = false, unique = true)
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    private LlmConnection llmConnection;

    @NotNull
    @Column(name = "SUPPORTS_WEB_SEARCH", nullable = false)
    private Boolean supportsWebSearch = false;

    @NotNull
    @Column(name = "ACTIVE", nullable = false)
    private Boolean active = true;

    @InstanceName
    @DependsOnProperties({"llmConnection", "office"})
    public String getDisplayName() {
        String connectionName = llmConnection != null ? llmConnection.getName() : null;
        if (office != null) {
            return connectionName != null ? office.getName() + " / " + connectionName : office.getName();
        }
        return connectionName;
    }

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public LlmConnection getLlmConnection() {
        return llmConnection;
    }

    public void setLlmConnection(LlmConnection llmConnection) {
        this.llmConnection = llmConnection;
    }

    public Boolean getSupportsWebSearch() {
        return supportsWebSearch;
    }

    public void setSupportsWebSearch(Boolean supportsWebSearch) {
        this.supportsWebSearch = supportsWebSearch;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }
}