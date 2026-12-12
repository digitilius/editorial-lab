// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.validation.CustomValidationException;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration test for {@link MembershipService} and the Membership Update Service.
 */
@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
public class MembershipServiceTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    MembershipService membershipService;

    @Autowired
    MembershipUpdateService membershipUpdateService;

    final List<Membership> memberships = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();
    final List<User> users = new ArrayList<>();

    @Test
    void findsRoleOfActiveMemberOnly() {
        EditorialOffice office = createOffice();
        User editor = createUser();
        User inactiveEditor = createUser();
        User stranger = createUser();
        createMembership(editor, office, MembershipRole.EDITOR, true);
        createMembership(inactiveEditor, office, MembershipRole.EDITOR, false);

        assertThat(membershipService.findRole(editor.getId(), office.getId())).contains(MembershipRole.EDITOR);
        assertThat(membershipService.isActiveMember(editor.getId(), office.getId())).isTrue();
        assertThat(membershipService.findRole(inactiveEditor.getId(), office.getId())).isEmpty();
        assertThat(membershipService.isActiveMember(inactiveEditor.getId(), office.getId())).isFalse();
        assertThat(membershipService.findRole(stranger.getId(), office.getId())).isEmpty();
        assertThat(membershipService.isActiveMember(stranger.getId(), office.getId())).isFalse();
    }

    @Test
    void checksActionRoleAgainstActiveMembership() {
        EditorialOffice office = createOffice();
        User editor = createUser();
        User author = createUser();
        createMembership(editor, office, MembershipRole.EDITOR, true);
        createMembership(author, office, MembershipRole.AUTHOR, true);

        assertThat(membershipService.requireRole(editor.getId(), office.getId(), MembershipRole.EDITOR))
                .isEqualTo(MembershipRole.EDITOR);
        assertThat(membershipService.isActiveMember(author.getId(), office.getId())).isTrue();
        assertThatThrownBy(() -> membershipService.requireRole(
                author.getId(), office.getId(), MembershipRole.EDITOR))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void rejectsRemovingDeactivatingDemotingOrMovingLastActiveEditor() {
        User user = createUser();
        EditorialOffice office = createOffice();
        EditorialOffice otherOffice = createOffice();
        Membership editor = createMembership(user, office, MembershipRole.EDITOR, true);

        assertThatThrownBy(() -> dataManager.remove(editor)).isInstanceOf(CustomValidationException.class);
        assertThat(findMembership(editor)).isPresent();

        editor.setActive(false);
        assertThatThrownBy(() -> dataManager.save(editor)).isInstanceOf(CustomValidationException.class);
        Membership reloaded = findMembership(editor).orElseThrow();
        assertThat(reloaded.getActive()).isTrue();

        reloaded.setRole(MembershipRole.AUTHOR);
        assertThatThrownBy(() -> dataManager.save(reloaded)).isInstanceOf(CustomValidationException.class);
        assertThat(findMembership(editor).orElseThrow().getRole()).isEqualTo(MembershipRole.EDITOR);

        Membership moved = findMembership(editor).orElseThrow();
        moved.setOffice(otherOffice);
        assertThatThrownBy(() -> dataManager.save(moved)).isInstanceOf(CustomValidationException.class);
        assertThat(findMembership(editor).orElseThrow().getOffice().getId()).isEqualTo(office.getId());
    }

    @Test
    void allowsRemovingEditorWhenAnotherActiveEditorRemains() {
        EditorialOffice office = createOffice();
        Membership first = createMembership(createUser(), office, MembershipRole.EDITOR, true);
        createMembership(createUser(), office, MembershipRole.EDITOR, true);

        dataManager.remove(first);

        assertThat(findMembership(first)).isEmpty();
    }

    @Test
    void allowsDeactivatingEditorWhenAnotherActiveEditorRemains() {
        EditorialOffice office = createOffice();
        Membership first = createMembership(createUser(), office, MembershipRole.EDITOR, true);
        createMembership(createUser(), office, MembershipRole.EDITOR, true);
        first.setActive(false);

        dataManager.save(first);

        assertThat(findMembership(first).orElseThrow().getActive()).isFalse();
    }

    @Test
    void allowsDemotingEditorWhenAnotherActiveEditorRemains() {
        EditorialOffice office = createOffice();
        Membership first = createMembership(createUser(), office, MembershipRole.EDITOR, true);
        createMembership(createUser(), office, MembershipRole.EDITOR, true);
        first.setRole(MembershipRole.AUTHOR);

        dataManager.save(first);

        assertThat(findMembership(first).orElseThrow().getRole()).isEqualTo(MembershipRole.AUTHOR);
    }

    @Test
    void allowsRemovingInactiveEditorAndNonEditorMembership() {
        EditorialOffice office = createOffice();
        createMembership(createUser(), office, MembershipRole.EDITOR, true);
        Membership inactiveEditor = createMembership(createUser(), office, MembershipRole.EDITOR, false);
        Membership agent = createMembership(createUser(), office, MembershipRole.AGENT, true);

        dataManager.remove(inactiveEditor);
        dataManager.remove(agent);

        assertThat(findMembership(inactiveEditor)).isEmpty();
        assertThat(findMembership(agent)).isEmpty();
    }

    @Test
    void updateServiceRejectsRemovingDeactivatingAndDemotingLastActiveEditor() {
        User user = createUser();
        EditorialOffice office = createOffice();
        Membership editor = createMembership(user, office, MembershipRole.EDITOR, true);

        assertThatThrownBy(() -> membershipUpdateService.remove(editor))
                .isInstanceOf(CustomValidationException.class);

        editor.setActive(false);
        assertThatThrownBy(() -> membershipUpdateService.save(editor, new SaveContext()))
                .isInstanceOf(CustomValidationException.class);

        Membership reloaded = findMembership(editor).orElseThrow();
        reloaded.setRole(MembershipRole.AUTHOR);
        assertThatThrownBy(() -> membershipUpdateService.save(reloaded, new SaveContext()))
                .isInstanceOf(CustomValidationException.class);
    }

    @Test
    void updateServiceAllowsRemovingAndDeactivatingEditorWhenAnotherActiveEditorRemains() {
        EditorialOffice office = createOffice();
        Membership removed = createMembership(createUser(), office, MembershipRole.EDITOR, true);
        Membership deactivated = createMembership(createUser(), office, MembershipRole.EDITOR, true);
        createMembership(createUser(), office, MembershipRole.EDITOR, true);

        membershipUpdateService.remove(removed);
        deactivated = findMembership(deactivated).orElseThrow();
        deactivated.setActive(false);
        membershipUpdateService.save(deactivated, new SaveContext());

        assertThat(findMembership(removed)).isEmpty();
        assertThat(findMembership(deactivated).orElseThrow().getActive()).isFalse();
    }

    @AfterEach
    void tearDown() {
        memberships.forEach(this::removeIgnoringRule);
        offices.forEach(this::removeIgnoringRule);
        users.forEach(this::removeIgnoringRule);
    }

    private User createUser() {
        User user = dataManager.create(User.class);
        user.setUsername("member-" + System.nanoTime());
        user = dataManager.save(user);
        users.add(user);
        return user;
    }

    private EditorialOffice createOffice() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Membership test office");
        office.setSlug("membership-test-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private Membership createMembership(User user, EditorialOffice office, MembershipRole role, boolean active) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(role);
        membership.setActive(active);
        membership = dataManager.save(membership);
        memberships.add(membership);
        return membership;
    }

    private Optional<Membership> findMembership(Membership membership) {
        return dataManager.load(Membership.class).id(membership.getId()).optional();
    }

    /**
     * Removes test data bypassing the last-editor rule, which is the subject under test.
     * The entity changed event is skipped, so the update service listener does not run.
     */
    private void removeIgnoringRule(Object entity) {
        try {
            dataManager.save(new SaveContext()
                    .removing(entity)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        } catch (RuntimeException ignored) {
            // The entity may have already been removed by the test itself.
        }
    }
}
