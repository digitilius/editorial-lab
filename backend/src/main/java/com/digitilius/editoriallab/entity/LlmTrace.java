// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.annotation.JmixEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;

@JmixEntity
@Table(name = "EDITLAB_LLM_TRACE", indexes = {
        @Index(name = "IDX_EDITLAB_LLM_TRACE_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_UNQ_EDITLAB_LLM_TRACE_USAGE_RECORD",
                columnList = "USAGE_RECORD_ID", unique = true),
        @Index(name = "IDX_EDITLAB_LLM_TRACE_AT", columnList = "OCCURRED_AT")
})
@Entity(name = "editlab_LlmTrace")
public class LlmTrace extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @JoinColumn(name = "USAGE_RECORD_ID", unique = true)
    @OneToOne(fetch = FetchType.LAZY)
    private UsageRecord usageRecord;

    @Column(name = "CORRELATION_ID")
    private String correlationId;

    @JoinColumn(name = "PROMPT_VERSION_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private PromptVersion promptVersion;

    @Column(name = "MODEL")
    private String model;

    @Lob
    @Column(name = "REQUEST")
    private String request;

    @Lob
    @Column(name = "RESPONSE")
    private String response;

    @NotNull
    @Column(name = "OCCURRED_AT", nullable = false)
    private OffsetDateTime at;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public UsageRecord getUsageRecord() {
        return usageRecord;
    }

    public void setUsageRecord(UsageRecord usageRecord) {
        this.usageRecord = usageRecord;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    public PromptVersion getPromptVersion() {
        return promptVersion;
    }

    public void setPromptVersion(PromptVersion promptVersion) {
        this.promptVersion = promptVersion;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getRequest() {
        return request;
    }

    public void setRequest(String request) {
        this.request = request;
    }

    public String getResponse() {
        return response;
    }

    public void setResponse(String response) {
        this.response = response;
    }

    public OffsetDateTime getAt() {
        return at;
    }

    public void setAt(OffsetDateTime at) {
        this.at = at;
    }
}