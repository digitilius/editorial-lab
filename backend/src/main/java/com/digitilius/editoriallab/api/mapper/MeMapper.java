// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.dto.MeDto;
import com.digitilius.editoriallab.api.dto.MembershipDto;
import com.digitilius.editoriallab.api.dto.OfficeRefDto;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component("editlab_MeMapper")
public class MeMapper {

    public MeDto toDto(User user, List<Membership> memberships) {
        UUID defaultOffice = user.getDefaultOffice() == null ? null : user.getDefaultOffice().getId();
        return new MeDto(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getFirstName(),
                user.getLastName(),
                memberships.stream().map(this::toMembershipDto).toList(),
                defaultOffice);
    }

    private MembershipDto toMembershipDto(Membership membership) {
        EditorialOffice office = membership.getOffice();
        OfficeRefDto officeRef = new OfficeRefDto(office.getId(), office.getName(), office.getSlug());
        MembershipRole role = membership.getRole();
        String roleId = role == null ? null : role.getId();
        return new MembershipDto(
                membership.getId(),
                officeRef,
                roleId,
                Boolean.TRUE.equals(membership.getActive()));
    }
}