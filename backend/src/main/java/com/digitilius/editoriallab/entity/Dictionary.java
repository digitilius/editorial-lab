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
import jakarta.validation.constraints.NotNull;

/**
 * Office terminology dictionary. {@code office == null} means a shared dictionary usable by any office;
 * offices attach dictionaries via {@link OfficeSettings#getDictionaries()}.
 */
@JmixEntity
@Table(name = "EDITLAB_DICTIONARY", indexes = {
        @Index(name = "IDX_EDITLAB_DICTIONARY_OFFICE", columnList = "OFFICE_ID")
})
@Entity(name = "editlab_Dictionary")
public class Dictionary extends BasicEntity {

    @JoinColumn(name = "OFFICE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private EditorialOffice office;

    @NotNull
    @Column(name = "KIND", nullable = false, length = 50)
    private String kind;

    @InstanceName
    @Column(name = "NAME", length = 255)
    private String name;

    @Column(name = "IS_DEFAULT")
    private Boolean isDefault = false;

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public DictionaryKind getKind() {
        return kind == null ? null : DictionaryKind.fromId(kind);
    }

    public void setKind(DictionaryKind kind) {
        this.kind = kind == null ? null : kind.getId();
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Boolean getIsDefault() {
        return isDefault;
    }

    public void setIsDefault(Boolean isDefault) {
        this.isDefault = isDefault == null ? false : isDefault;
    }
}
