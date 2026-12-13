// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.ArticleProfile;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.security.AccessDeniedException;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration test for the {@link IsolationRole} row-level role: two offices with their own users
 * and data, and checks that only offices with an active membership are visible and writable.
 */
@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
public class IsolationRoleTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    EditorialOffice officeA;
    EditorialOffice officeB;
    User userOnlyA;
    User userBoth;
    User userInactive;
    User userAdmin;
    User userEditor;
    OfficeData dataA;
    OfficeData dataB;

    final List<RoleAssignmentEntity> roleAssignments = new ArrayList<>();
    final List<ArticleProfile> profiles = new ArrayList<>();
    final List<DictionaryEntry> entries = new ArrayList<>();
    final List<OfficeSettings> settings = new ArrayList<>();
    final List<Dictionary> dictionaries = new ArrayList<>();
    final List<Membership> memberships = new ArrayList<>();
    final List<EditorialOffice> offices = new ArrayList<>();
    final List<User> users = new ArrayList<>();

    @BeforeEach
    void setUp() {
        officeA = createOffice("A");
        officeB = createOffice("B");

        userOnlyA = createUser("only-a");
        userBoth = createUser("both");
        userInactive = createUser("inactive");
        userAdmin = createUser("admin-role");
        userEditor = createUser("editor");

        createMembership(userOnlyA, officeA, true);
        createMembership(userBoth, officeA, true);
        createMembership(userBoth, officeB, true);
        createMembership(userInactive, officeB, false);
        createMembership(userEditor, officeA, true);

        assignRole(userOnlyA, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(userOnlyA, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(userBoth, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(userBoth, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(userInactive, MemberRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(userInactive, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        assignRole(userEditor, EditorRole.CODE, RoleAssignmentRoleType.RESOURCE);
        assignRole(userEditor, IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL);
        // The admin role is deliberately not combined with isolation.
        assignRole(userAdmin, AdminRole.CODE, RoleAssignmentRoleType.RESOURCE);

        dataA = createOfficeData(officeA, "A");
        dataB = createOfficeData(officeB, "B");
    }

    @Test
    void memberSeesOnlyTheOfficeWithActiveMembership() {
        assertThat(idsAs(userOnlyA, EditorialOffice.class)).containsExactly(officeA.getId());
        assertThat(officeIdsAs(userOnlyA, Membership.class, Membership::getOffice)).containsOnly(officeA.getId());
        assertThat(officeIdsAs(userOnlyA, OfficeSettings.class, OfficeSettings::getOffice)).containsOnly(officeA.getId());
        assertThat(officeIdsAs(userOnlyA, Dictionary.class, Dictionary::getOffice)).containsOnly(officeA.getId());
        assertThat(officeIdsAs(userOnlyA, DictionaryEntry.class, DictionaryEntry::getOffice)).containsOnly(officeA.getId());
        assertThat(officeIdsAs(userOnlyA, ArticleProfile.class, ArticleProfile::getOffice)).containsOnly(officeA.getId());
    }

    @Test
    void memberWithActiveMembershipsInBothOfficesSeesBoth() {
        assertThat(idsAs(userBoth, EditorialOffice.class))
                .containsExactlyInAnyOrder(officeA.getId(), officeB.getId());
        assertThat(officeIdsAs(userBoth, Membership.class, Membership::getOffice))
                .containsOnly(officeA.getId(), officeB.getId());
        assertThat(officeIdsAs(userBoth, OfficeSettings.class, OfficeSettings::getOffice))
                .containsOnly(officeA.getId(), officeB.getId());
        assertThat(officeIdsAs(userBoth, Dictionary.class, Dictionary::getOffice))
                .containsOnly(officeA.getId(), officeB.getId());
        assertThat(officeIdsAs(userBoth, DictionaryEntry.class, DictionaryEntry::getOffice))
                .containsOnly(officeA.getId(), officeB.getId());
        assertThat(officeIdsAs(userBoth, ArticleProfile.class, ArticleProfile::getOffice))
                .containsOnly(officeA.getId(), officeB.getId());
    }

    @Test
    void inactiveMembershipDoesNotGrantVisibility() {
        assertThat(idsAs(userInactive, EditorialOffice.class)).isEmpty();
        assertThat(idsAs(userInactive, Membership.class)).isEmpty();
        assertThat(idsAs(userInactive, OfficeSettings.class)).isEmpty();
        assertThat(idsAs(userInactive, Dictionary.class)).isEmpty();
        assertThat(idsAs(userInactive, DictionaryEntry.class)).isEmpty();
        assertThat(idsAs(userInactive, ArticleProfile.class)).isEmpty();
    }

    @Test
    void adminRoleWithoutIsolationSeesAllOffices() {
        assertThat(idsAs(userAdmin, EditorialOffice.class))
                .containsExactlyInAnyOrder(officeA.getId(), officeB.getId());
        assertThat(officeIdsAs(userAdmin, Membership.class, Membership::getOffice))
                .containsOnly(officeA.getId(), officeB.getId());
        assertThat(officeIdsAs(userAdmin, OfficeSettings.class, OfficeSettings::getOffice))
                .containsOnly(officeA.getId(), officeB.getId());
        assertThat(officeIdsAs(userAdmin, Dictionary.class, Dictionary::getOffice))
                .containsOnly(officeA.getId(), officeB.getId());
        assertThat(officeIdsAs(userAdmin, DictionaryEntry.class, DictionaryEntry::getOffice))
                .containsOnly(officeA.getId(), officeB.getId());
        assertThat(officeIdsAs(userAdmin, ArticleProfile.class, ArticleProfile::getOffice))
                .containsOnly(officeA.getId(), officeB.getId());
    }

    @Test
    void editorCannotCreateDataInAnotherOffice() {
        Dictionary foreignDictionary = dataManager.create(Dictionary.class);
        foreignDictionary.setOffice(officeB);
        foreignDictionary.setKind(DictionaryKind.GLOSSARY);
        foreignDictionary.setName("Foreign glossary");

        assertThatThrownBy(() -> systemAuthenticator.withUser(userEditor.getUsername(),
                () -> dataManager.save(foreignDictionary)))
                .isInstanceOf(AccessDeniedException.class);

        Dictionary ownDictionary = dataManager.create(Dictionary.class);
        ownDictionary.setOffice(officeA);
        ownDictionary.setKind(DictionaryKind.GLOSSARY);
        ownDictionary.setName("Own glossary");

        Dictionary saved = systemAuthenticator.withUser(userEditor.getUsername(),
                () -> dataManager.save(ownDictionary));
        dictionaries.add(saved);

        assertThat(saved.getId()).isNotNull();
        assertThat(idsAs(userEditor, Dictionary.class))
                .contains(dataA.dictionary().getId(), ownDictionary.getId())
                .doesNotContain(dataB.dictionary().getId());
    }

    @Test
    void memberUpdatesOnlyOwnUserRecord() {
        User ownCopy = loadUserAs(userOnlyA, userOnlyA);
        ownCopy.setFirstName("Own");
        User saved = systemAuthenticator.withUser(userOnlyA.getUsername(), () -> dataManager.save(ownCopy));
        assertThat(saved.getFirstName()).isEqualTo("Own");
        // Keep the current version for the cleanup, which removes the user.
        users.replaceAll(user -> user.getId().equals(saved.getId()) ? saved : user);

        User foreignCopy = loadUserAs(userOnlyA, userBoth);
        foreignCopy.setFirstName("Foreign");
        assertThatThrownBy(() -> systemAuthenticator.withUser(userOnlyA.getUsername(),
                () -> dataManager.save(foreignCopy)))
                .isInstanceOf(AccessDeniedException.class);

        User stored = dataManager.load(User.class).id(userBoth.getId()).one();
        assertThat(stored.getFirstName()).isNull();
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.deleteForOffices(dataManager, offices);
        roleAssignments.forEach(this::remove);
        profiles.forEach(this::remove);
        entries.forEach(this::remove);
        settings.forEach(this::remove);
        dictionaries.forEach(this::remove);
        memberships.forEach(this::remove);
        offices.forEach(this::remove);
        users.forEach(this::remove);
    }

    private EditorialOffice createOffice(String suffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Isolation office " + suffix);
        office.setSlug("isolation-" + suffix.toLowerCase() + "-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private User createUser(String suffix) {
        User user = dataManager.create(User.class);
        user.setUsername("isolation-" + suffix + "-" + System.nanoTime());
        user = dataManager.save(user);
        users.add(user);
        return user;
    }

    private void createMembership(User user, EditorialOffice office, boolean active) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        // A non-editor membership keeps the last-editor rule out of the test scope.
        membership.setRole(MembershipRole.AUTHOR);
        membership.setActive(active);
        membership = dataManager.save(membership);
        memberships.add(membership);
    }

    private void assignRole(User user, String roleCode, String roleType) {
        RoleAssignmentEntity assignment = dataManager.create(RoleAssignmentEntity.class);
        assignment.setUsername(user.getUsername());
        assignment.setRoleCode(roleCode);
        assignment.setRoleType(roleType);
        roleAssignments.add(dataManager.save(assignment));
    }

    private OfficeData createOfficeData(EditorialOffice office, String suffix) {
        OfficeSettings officeSettings = dataManager.create(OfficeSettings.class);
        officeSettings.setOffice(office);
        officeSettings = dataManager.save(officeSettings);
        settings.add(officeSettings);

        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary.setName("Glossary " + suffix);
        dictionary = dataManager.save(dictionary);
        dictionaries.add(dictionary);

        DictionaryEntry entry = dataManager.create(DictionaryEntry.class);
        entry.setOffice(office);
        entry.setDictionary(dictionary);
        entry.setTerm("term-" + suffix);
        entry = dataManager.save(entry);
        entries.add(entry);

        ArticleProfile profile = dataManager.create(ArticleProfile.class);
        profile.setOffice(office);
        profile.setName("Profile " + suffix);
        profile = dataManager.save(profile);
        profiles.add(profile);

        return new OfficeData(officeSettings, dictionary, entry, profile);
    }

    private <T extends BasicEntity> List<T> loadAllAs(String username, Class<T> entityClass) {
        return systemAuthenticator.withUser(username, () -> dataManager.load(entityClass).all().list());
    }

    private <T extends BasicEntity> List<UUID> idsAs(User user, Class<T> entityClass) {
        return loadAllAs(user.getUsername(), entityClass).stream()
                .map(BasicEntity::getId)
                .toList();
    }

    private <T extends BasicEntity> List<UUID> officeIdsAs(User user, Class<T> entityClass,
                                                           Function<T, EditorialOffice> officeExtractor) {
        return loadAllAs(user.getUsername(), entityClass).stream()
                .map(entity -> officeExtractor.apply(entity).getId())
                .toList();
    }

    private User loadUserAs(User actor, User target) {
        return systemAuthenticator.withUser(actor.getUsername(),
                () -> dataManager.load(User.class).id(target.getId()).one());
    }

    private void remove(Object entity) {
        dataManager.remove(entity);
    }

    private record OfficeData(OfficeSettings settings, Dictionary dictionary,
                              DictionaryEntry entry, ArticleProfile profile) {
    }
}
