// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.Me;
import com.digitilius.editoriallab.api.generated.model.Membership;
import com.digitilius.editoriallab.api.generated.model.MembershipRole;
import com.digitilius.editoriallab.api.generated.model.OfficeRef;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.User;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component("editlab_MeMapper")
public class MeMapper {

    public Me toMe(User user, List<com.digitilius.editoriallab.entity.Membership> memberships) {
        Me me = new Me();
        me.setId(user.getId());
        me.setUsername(user.getUsername());
        me.setEmail(user.getEmail());
        me.setFirstName(user.getFirstName());
        me.setLastName(user.getLastName());
        me.setMemberships(memberships.stream().map(this::toMembership).toList());
        UUID defaultOffice = user.getDefaultOffice() == null ? null : user.getDefaultOffice().getId();
        me.setDefaultOffice(defaultOffice);
        return me;
    }

    private Membership toMembership(com.digitilius.editoriallab.entity.Membership membership) {
        EditorialOffice office = membership.getOffice();
        OfficeRef officeRef = new OfficeRef(office.getId(), office.getName());
        officeRef.setSlug(office.getSlug());

        Membership model = new Membership(membership.getId(), officeRef, toApiRole(membership.getRole()));
        model.setActive(membership.getActive());
        return model;
    }

    private static MembershipRole toApiRole(com.digitilius.editoriallab.entity.MembershipRole role) {
        if (role == null || role.getId() == null) {
            return null;
        }
        return MembershipRole.fromValue(role.getId());
    }
}