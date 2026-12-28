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

import java.time.OffsetDateTime;

@JmixEntity
@Table(name = "EDITLAB_INVITE_REDEMPTION", indexes = {
        @Index(name = "IDX_EDITLAB_INVITE_REDEMPTION_INVITE", columnList = "INVITE_ID"),
        @Index(name = "IDX_EDITLAB_INVITE_REDEMPTION_USER", columnList = "USER_ID"),
        @Index(name = "IDX_EDITLAB_INVITE_REDEMPTION_OFFICE", columnList = "OFFICE_ID")
})
@Entity(name = "editlab_InviteRedemption")
public class InviteRedemption extends BasicEntity {

    @NotNull
    @JoinColumn(name = "INVITE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Invite invite;

    @NotNull
    @JoinColumn(name = "USER_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private User user;

    @NotNull
    @JoinColumn(name = "OFFICE_ID", nullable = false)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private EditorialOffice office;

    @NotNull
    @Column(name = "REDEEMED_AT", nullable = false)
    private OffsetDateTime redeemedAt;

    public Invite getInvite() {
        return invite;
    }

    public void setInvite(Invite invite) {
        this.invite = invite;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public EditorialOffice getOffice() {
        return office;
    }

    public void setOffice(EditorialOffice office) {
        this.office = office;
    }

    public OffsetDateTime getRedeemedAt() {
        return redeemedAt;
    }

    public void setRedeemedAt(OffsetDateTime redeemedAt) {
        this.redeemedAt = redeemedAt;
    }

    @InstanceName
    @DependsOnProperties({"user", "office", "redeemedAt"})
    public String getDisplayName() {
        String userLabel = user != null ? user.getDisplayName() : null;
        String officeLabel = office != null ? office.getName() : null;
        if (userLabel != null && officeLabel != null) {
            return userLabel + " → " + officeLabel;
        }
        return userLabel != null ? userLabel : officeLabel != null ? officeLabel : "";
    }
}