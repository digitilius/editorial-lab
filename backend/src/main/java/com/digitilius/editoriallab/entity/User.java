// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.jmix.core.HasTimeZone;
import io.jmix.core.annotation.Secret;
import io.jmix.core.entity.annotation.SystemLevel;
import io.jmix.core.metamodel.annotation.DependsOnProperties;
import io.jmix.core.metamodel.annotation.InstanceName;
import io.jmix.core.metamodel.annotation.JmixEntity;
import io.jmix.security.authentication.JmixUserDetails;
import io.jmix.security.user.PasswordChangeRequired;
import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.GrantedAuthority;

import java.util.Collection;
import java.util.Collections;

@JmixEntity
@Entity(name = "editlab_User")
@Table(name = "EDITLAB_USER", indexes = {
        @Index(name = "IDX_EDITLAB_USER_ON_USERNAME", columnList = "USERNAME", unique = true),
        @Index(name = "IDX_UNQ_EDITLAB_USER_ON_EMAIL", columnList = "EMAIL", unique = true),
        @Index(name = "IDX_EDITLAB_USER_DEFAULT_OFFICE", columnList = "DEFAULT_OFFICE_ID")
})
public class User extends BasicEntity implements JmixUserDetails, HasTimeZone {

    @NotNull
    @Column(name = "KIND", nullable = false, length = 50)
    private String kind = UserKind.HUMAN.getId();

    @NotNull
    @Column(name = "USERNAME", nullable = false, length = 64)
    private String username;

    @Secret
    @SystemLevel
    @Column(name = "PASSWORD")
    private String password;

    @Column(name = "FIRST_NAME", length = 255)
    private String firstName;

    @Column(name = "LAST_NAME", length = 255)
    private String lastName;

    @Email
    @Column(name = "EMAIL", length = 254)
    private String email;

    @Column(name = "ACTIVE")
    private Boolean active = true;

    @Column(name = "TIME_ZONE_ID")
    private String timeZoneId;

    @PasswordChangeRequired
    @Column(name = "PASSWORD_CHANGE_REQUIRED")
    private Boolean passwordChangeRequired = false;

    @JoinColumn(name = "DEFAULT_OFFICE_ID")
    @ManyToOne(fetch = FetchType.LAZY)
    private EditorialOffice defaultOffice;

    @Column(name = "ONBOARDING_STATE", length = 16)
    private String onboardingState;

    @Column(name = "PREFERRED_START_FLOW", length = 16)
    private String preferredStartFlow;

    @Transient
    private Collection<? extends GrantedAuthority> authorities;

    @JsonIgnore
    public EditorialOffice getDefaultOffice() {
        return defaultOffice;
    }

    public void setDefaultOffice(EditorialOffice defaultOffice) {
        this.defaultOffice = defaultOffice;
    }

    public UserKind getKind() {
        return kind == null ? null : UserKind.fromId(kind);
    }

    public void setKind(UserKind kind) {
        this.kind = kind == null ? null : kind.getId();
    }

    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return username;
    }

    public void setUsername(final String username) {
        this.username = username;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(final Boolean active) {
        this.active = active == null ? true : active;
    }

    public void setPassword(final String password) {
        this.password = password;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(final String email) {
        this.email = email;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(final String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(final String lastName) {
        this.lastName = lastName;
    }

    public Boolean getPasswordChangeRequired() {
        return passwordChangeRequired;
    }

    public void setPasswordChangeRequired(final Boolean passwordChangeRequired) {
        this.passwordChangeRequired = passwordChangeRequired == null ? false : passwordChangeRequired;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities != null ? authorities : Collections.emptyList();
    }

    @Override
    public void setAuthorities(final Collection<? extends GrantedAuthority> authorities) {
        this.authorities = authorities;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return Boolean.TRUE.equals(active);
    }

    @InstanceName
    @DependsOnProperties({"firstName", "lastName", "username"})
    public String getDisplayName() {
        return String.format("%s %s [%s]", (firstName != null ? firstName : ""),
                (lastName != null ? lastName : ""), username).trim();
    }

    @Override
    public String getTimeZoneId() {
        return timeZoneId;
    }

    @Override
    public boolean isAutoTimeZone() {
        return true;
    }

    public void setTimeZoneId(final String timeZoneId) {
        this.timeZoneId = timeZoneId;
    }

    public OnboardingState getOnboardingState() {
        return OnboardingState.fromId(onboardingState);
    }

    public void setOnboardingState(OnboardingState onboardingState) {
        this.onboardingState = onboardingState == null ? null : onboardingState.getId();
    }

    public StartFlow getPreferredStartFlow() {
        return StartFlow.fromId(preferredStartFlow);
    }

    public void setPreferredStartFlow(StartFlow preferredStartFlow) {
        this.preferredStartFlow = preferredStartFlow == null ? null : preferredStartFlow.getId();
    }
}
