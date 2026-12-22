// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserKind;
import io.jmix.securitydata.user.AbstractDatabaseUserRepository;
import org.springframework.context.annotation.Primary;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

@Primary
@Component("editlab_UserRepository")
public class DatabaseUserRepository extends AbstractDatabaseUserRepository<User> {

    @Override
    protected Class<User> getUserClass() {
        return User.class;
    }

    @Override
    protected void initSystemUser(final User systemUser) {
        final Collection<GrantedAuthority> authorities = getGrantedAuthoritiesBuilder()
                .addResourceRole(FullAccessRole.CODE)
                .build();
        systemUser.setAuthorities(authorities);
    }

    @Override
    protected void initAnonymousUser(final User anonymousUser) {
    }

    @Override
    public User loadUserByUsername(String username) {
        User details = super.loadUserByUsername(username);
        rejectAgentLogin(details);
        return details;
    }

    @Override
    public List<User> getByUsernameLike(String username) {
        return super.getByUsernameLike(username).stream()
                .filter(user -> user.getKind() != UserKind.AGENT)
                .toList();
    }

    private static void rejectAgentLogin(User details) {
        if (details instanceof User user && user.getKind() == UserKind.AGENT) {
            throw new DisabledException("User is disabled");
        }
    }
}
