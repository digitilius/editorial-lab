// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserKind;
import io.jmix.core.DataManager;
import io.jmix.core.security.Authenticated;
import io.jmix.data.exception.UniqueConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Ensures a single {@link UserKind#AGENT} user with an active {@link MembershipRole#AUTHOR} membership
 * exists per editorial office.
 */
@Service("editlab_AgentIdentityService")
public class AgentIdentityService {

    private static final Logger LOG = LoggerFactory.getLogger(AgentIdentityService.class);

    private static final String AGENT_USERNAME_PREFIX = "agent-";
    private static final int USERNAME_MAX_LENGTH = 64;
    private static final int EMAIL_MAX_LENGTH = 254;
    private static final String AGENT_EMAIL_DOMAIN = "@agents.editorial-lab.invalid";

    static final String IDX_EDITLAB_USER_ON_USERNAME = "IDX_EDITLAB_USER_ON_USERNAME";
    static final String IDX_UNQ_EDITLAB_USER_ON_EMAIL = "IDX_UNQ_EDITLAB_USER_ON_EMAIL";
    static final String IDX_UNQ_EDITLAB_MEMBERSHIP_USER_OFFICE = "IDX_UNQ_EDITLAB_MEMBERSHIP_USER_OFFICE";

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final DataManager dataManager;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate requiresNew;

    public AgentIdentityService(DataManager dataManager,
                                PasswordEncoder passwordEncoder,
                                PlatformTransactionManager transactionManager) {
        this.dataManager = dataManager;
        this.passwordEncoder = passwordEncoder;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Idempotent: returns the office agent's active author membership, creating the user and membership
     * when missing.
     */
    @Authenticated
    @Transactional
    public Membership ensureAgent(UUID officeId) {
        Optional<Membership> existing = findAgentMembership(officeId);
        if (existing.isPresent()) {
            return existing.get();
        }

        EditorialOffice office = dataManager.load(EditorialOffice.class)
                .id(officeId)
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Editorial office not found: " + officeId));

        String username = agentUsername(office);
        String email = agentEmail(office);

        Optional<User> userByUsername = loadUserByUsername(username);
        if (userByUsername.isPresent() && userByUsername.get().getKind() != UserKind.AGENT) {
            throw new IllegalStateException(
                    "Cannot create office agent: username '" + username + "' is already used by a human user");
        }

        User agentUser = userByUsername.orElseGet(() -> createAgentUserRequiresNew(username, email));

        Optional<Membership> afterUser = findAgentMembership(officeId);
        if (afterUser.isPresent()) {
            return afterUser.get();
        }

        createAgentMembershipRequiresNew(agentUser, office);

        return findAgentMembership(officeId)
                .orElseThrow(() -> new IllegalStateException("Agent membership missing after ensure for " + officeId));
    }

    public Optional<Membership> findAgentMembership(UUID officeId) {
        List<Membership> matches = dataManager.load(Membership.class)
                .query("select m from editlab_Membership m join fetch m.user "
                        + "where m.office.id = :officeId and m.user.kind = :kind "
                        + "order by m.createdDate asc, m.id asc")
                .parameter("officeId", officeId)
                .parameter("kind", UserKind.AGENT.getId())
                .list();
        if (matches.isEmpty()) {
            return Optional.empty();
        }
        if (matches.size() > 1) {
            LOG.warn("Multiple agent memberships for office {}; using the oldest row", officeId);
        }
        return Optional.of(repairMembershipIfNeeded(matches.getFirst()));
    }

    public Optional<UUID> findAgentMembershipId(UUID officeId) {
        return findAgentMembership(officeId).map(Membership::getId);
    }

    public static String agentUsername(EditorialOffice office) {
        String slug = office.getSlug();
        if (slug != null && AGENT_USERNAME_PREFIX.length() + slug.length() <= USERNAME_MAX_LENGTH) {
            return AGENT_USERNAME_PREFIX + slug;
        }
        return AGENT_USERNAME_PREFIX + office.getId().toString().replace("-", "");
    }

    public static String agentEmail(EditorialOffice office) {
        String tag = agentEmailLocalTag(office);
        String email = "agent+" + tag + AGENT_EMAIL_DOMAIN;
        if (email.length() <= EMAIL_MAX_LENGTH) {
            return email;
        }
        String shortId = office.getId().toString().replace("-", "");
        email = "agent+" + shortId + AGENT_EMAIL_DOMAIN;
        if (email.length() <= EMAIL_MAX_LENGTH) {
            return email;
        }
        int maxTagLength = EMAIL_MAX_LENGTH - AGENT_EMAIL_DOMAIN.length() - "agent+".length();
        return "agent+" + shortId.substring(0, Math.max(1, maxTagLength)) + AGENT_EMAIL_DOMAIN;
    }

    private static String agentEmailLocalTag(EditorialOffice office) {
        String slug = office.getSlug();
        if (slug != null && AGENT_USERNAME_PREFIX.length() + slug.length() <= USERNAME_MAX_LENGTH) {
            return slug;
        }
        return office.getId().toString().replace("-", "");
    }

    private Membership repairMembershipIfNeeded(Membership membership) {
        boolean changed = false;
        if (membership.getRole() != MembershipRole.AUTHOR) {
            membership.setRole(MembershipRole.AUTHOR);
            changed = true;
        }
        if (!Boolean.TRUE.equals(membership.getActive())) {
            membership.setActive(true);
            changed = true;
        }
        if (changed) {
            return dataManager.save(membership);
        }
        return membership;
    }

    private User createAgentUserRequiresNew(String username, String email) {
        try {
            return requiresNew.execute(status -> {
                User user = dataManager.create(User.class);
                user.setUsername(username);
                user.setEmail(email);
                user.setKind(UserKind.AGENT);
                user.setFirstName("Agent");
                user.setLastName(null);
                user.setActive(true);
                user.setPassword(encodeRandomPassword());
                return dataManager.save(user);
            });
        } catch (RuntimeException e) {
            if (isUniqueViolation(e, IDX_EDITLAB_USER_ON_USERNAME)
                    || isUniqueViolation(e, IDX_UNQ_EDITLAB_USER_ON_EMAIL)) {
                return requiresNew.execute(
                        status -> loadUserByUsername(username).orElseThrow(
                                () -> new IllegalStateException("Agent user missing after unique race: " + username)));
            }
            throw e;
        }
    }

    private void createAgentMembershipRequiresNew(User agentUser, EditorialOffice office) {
        try {
            requiresNew.execute(status -> {
                Membership membership = dataManager.create(Membership.class);
                membership.setUser(agentUser);
                membership.setOffice(office);
                membership.setRole(MembershipRole.AUTHOR);
                membership.setActive(true);
                dataManager.save(membership);
                return null;
            });
        } catch (RuntimeException e) {
            if (isUniqueViolation(e, IDX_UNQ_EDITLAB_MEMBERSHIP_USER_OFFICE)) {
                requiresNew.execute(status -> {
                    findAgentMembership(office.getId()).orElseThrow(
                            () -> new IllegalStateException(
                                    "Agent membership missing after unique race for office " + office.getId()));
                    return null;
                });
                return;
            }
            throw e;
        }
    }

    private String encodeRandomPassword() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return passwordEncoder.encode(Base64.getEncoder().encodeToString(bytes));
    }

    private Optional<User> loadUserByUsername(String username) {
        return dataManager.load(User.class)
                .query("select u from editlab_User u where u.username = :username")
                .parameter("username", username)
                .optional();
    }

    static boolean isUniqueViolation(RuntimeException exception, String constraintName) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof UniqueConstraintViolationException violation) {
                return constraintName.equals(violation.getConstraintName());
            }
            current = current.getCause();
        }
        return false;
    }
}