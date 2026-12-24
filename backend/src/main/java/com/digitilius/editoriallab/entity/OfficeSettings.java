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
import jakarta.persistence.Lob;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import java.util.ArrayList;
import java.util.List;

@JmixEntity
@Table(name = "EDITLAB_OFFICE_SETTINGS", indexes = {
        @Index(name = "IDX_UNQ_EDITLAB_OFFICE_SETTINGS_OFFICE", columnList = "OFFICE_ID", unique = true),
        @Index(name = "IDX_EDITLAB_OFFICE_SETTINGS_STYLEGUIDE", columnList = "STYLEGUIDE_ID"),
        @Index(name = "IDX_EDITLAB_OFFICE_SETTINGS_GLOSSARY", columnList = "GLOSSARY_ID"),
        @Index(name = "IDX_EDITLAB_OFFICE_SETTINGS_DEFAULT_MODEL_CONNECTION",
                columnList = "DEFAULT_MODEL_CONNECTION_ID")
})
@Entity(name = "editlab_OfficeSettings")
public class OfficeSettings extends BasicEntity {

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    // Stored as JSON text until a JSON attribute mapping is chosen for the project.
    @Lob
    @Column(name = "TYPOGRAPHY_RULES")
    private String typographyRules;

    // Comma-separated CheckType ids; a collection of enums is not supported by the Jmix metamodel.
    @Lob
    @Column(name = "ENABLED_CHECKS")
    private String enabledChecks;

    @JoinColumn(name = "STYLEGUIDE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Dictionary styleguide;

    @JoinColumn(name = "GLOSSARY_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private Dictionary glossary;

    @Column(name = "LLM_TRACE_ENABLED")
    private Boolean llmTraceEnabled = false;

    @JoinColumn(name = "DEFAULT_MODEL_CONNECTION_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private ModelConnection defaultModelConnection;

    @JoinTable(
            name = "EDITLAB_OFFICE_STYLEGUIDE",
            joinColumns = @JoinColumn(name = "OFFICE_SETTINGS_ID"),
            inverseJoinColumns = @JoinColumn(name = "STYLEGUIDE_ID"))
    @ManyToMany(fetch = FetchType.LAZY)
    private List<Styleguide> styleguides = new ArrayList<>();

    @JoinTable(
            name = "EDITLAB_OFFICE_DICTIONARY",
            joinColumns = @JoinColumn(name = "OFFICE_SETTINGS_ID"),
            inverseJoinColumns = @JoinColumn(name = "DICTIONARY_ID"))
    @ManyToMany(fetch = FetchType.LAZY)
    private List<Dictionary> dictionaries = new ArrayList<>();

    @InstanceName
    @DependsOnProperties({"office"})
    public String getDisplayName() {
        return office != null ? office.getName() : null;
    }

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public String getTypographyRules() {
        return typographyRules;
    }

    public void setTypographyRules(String typographyRules) {
        this.typographyRules = typographyRules;
    }

    public String getEnabledChecks() {
        return enabledChecks;
    }

    public void setEnabledChecks(String enabledChecks) {
        this.enabledChecks = enabledChecks;
    }

    public Dictionary getStyleguide() {
        return styleguide;
    }

    public void setStyleguide(Dictionary styleguide) {
        this.styleguide = styleguide;
    }

    public Dictionary getGlossary() {
        return glossary;
    }

    public void setGlossary(Dictionary glossary) {
        this.glossary = glossary;
    }

    public Boolean getLlmTraceEnabled() {
        return llmTraceEnabled;
    }

    public void setLlmTraceEnabled(Boolean llmTraceEnabled) {
        this.llmTraceEnabled = llmTraceEnabled == null ? false : llmTraceEnabled;
    }

    public ModelConnection getDefaultModelConnection() {
        return defaultModelConnection;
    }

    public void setDefaultModelConnection(ModelConnection defaultModelConnection) {
        this.defaultModelConnection = defaultModelConnection;
    }

    public List<Styleguide> getStyleguides() {
        return styleguides;
    }

    public void setStyleguides(List<Styleguide> styleguides) {
        this.styleguides = styleguides == null ? new ArrayList<>() : styleguides;
    }

    public List<Dictionary> getDictionaries() {
        return dictionaries;
    }

    public void setDictionaries(List<Dictionary> dictionaries) {
        this.dictionaries = dictionaries == null ? new ArrayList<>() : dictionaries;
    }
}
