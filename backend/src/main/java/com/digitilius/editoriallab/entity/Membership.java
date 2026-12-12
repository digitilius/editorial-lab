// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.metamodel.annotation.JmixEntity;
import jakarta.persistence.*;

@JmixEntity
@Table(name = "EDITLAB_MEMBERSHIP", indexes = {
        @Index(name = "IDX_EDITLAB_MEMBERSHIP_OFFICE", columnList = "OFFICE_ID"),
        @Index(name = "IDX_UNQ_EDITLAB_MEMBERSHIP_USER_OFFICE", columnList = "USER_ID, OFFICE_ID", unique = true)
})
@Entity(name = "editlab_Membership")
public class Membership extends BasicEntity {
    @JoinColumn(name = "USER_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private User user;

    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @Column(name = "ROLE", length = 50)
    private String role;

    @Column(name = "ACTIVE")
    private Boolean active;

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    public MembershipRole getRole() {
        return role == null ? null : MembershipRole.fromId(role);
    }

    public void setRole(MembershipRole role) {
        this.role = role == null ? null : role.getId();
    }

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

}
