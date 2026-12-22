// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.bootstrap;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserKind;
import com.digitilius.editoriallab.security.AdminRole;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.UiMinimalRole;
import com.digitilius.editoriallab.service.FirstSliceSeedService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "main.datasource.url=jdbc:hsqldb:mem:first_slice_seed_it;DB_CLOSE_DELAY=-1",
        "editorial.seed.office-name=Editorial Lab",
        "editorial.seed.office-slug=editorial-lab-seed-it",
        "editorial.seed.anna-password=seed-it-anna",
        "editorial.seed.masha-password=seed-it-masha"
})
class FirstSliceSeedIntegrationTest {

    private static final String TEST_OFFICE_SLUG = "editorial-lab-seed-it";

    @Autowired
    FirstSliceSeedService seedService;

    @Autowired
    DataManager dataManager;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Test
    void runSeedTwiceIsIdempotent() {
        seedService.runSeed();
        assertSeedState();

        EditorialOffice office = loadOffice(TEST_OFFICE_SLUG);
        office.setName("Renamed office");
        dataManager.save(office);

        User anna = loadUser(FirstSliceSeedService.ANNA_USERNAME);
        anna.setFirstName("Renamed Anna");
        dataManager.save(anna);

        seedService.runSeed();

        EditorialOffice officeAfter = loadOffice(TEST_OFFICE_SLUG);
        assertThat(officeAfter.getName()).isEqualTo("Renamed office");
        assertThat(loadUser(FirstSliceSeedService.ANNA_USERNAME).getFirstName()).isEqualTo("Renamed Anna");
        assertSeedState();
    }

    private void assertSeedState() {
        assertThat(countOffices(TEST_OFFICE_SLUG)).isEqualTo(1);
        EditorialOffice office = loadOffice(TEST_OFFICE_SLUG);
        assertThat(office).isNotNull();
        assertThat(office.getName()).isNotBlank();

        assertThat(countOfficeSettings(office.getId())).isEqualTo(1);

        assertThat(roleAssignmentCount(FirstSliceSeedService.ADMIN_USERNAME, AdminRole.CODE,
                RoleAssignmentRoleType.RESOURCE)).isEqualTo(1);

        User anna = loadUser(FirstSliceSeedService.ANNA_USERNAME);
        User masha = loadUser(FirstSliceSeedService.MASHA_USERNAME);
        assertThat(anna).isNotNull();
        assertThat(masha).isNotNull();
        assertThat(passwordEncoder.matches("seed-it-anna", anna.getPassword())).isTrue();
        assertThat(passwordEncoder.matches("seed-it-masha", masha.getPassword())).isTrue();

        assertThat(membershipCount(anna.getUsername(), office.getId())).isEqualTo(1);
        assertThat(membershipCount(masha.getUsername(), office.getId())).isEqualTo(1);
        assertThat(membershipRole(anna.getUsername(), office.getId())).isEqualTo(MembershipRole.AUTHOR);
        assertThat(membershipRole(masha.getUsername(), office.getId())).isEqualTo(MembershipRole.EDITOR);

        assertThat(roleAssignmentCount(anna.getUsername(), MemberRole.CODE, RoleAssignmentRoleType.RESOURCE))
                .isEqualTo(1);
        assertThat(roleAssignmentCount(anna.getUsername(), IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL))
                .isEqualTo(1);
        assertThat(roleAssignmentCount(anna.getUsername(), OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL))
                .isEqualTo(1);
        assertThat(roleAssignmentCount(anna.getUsername(), UiMinimalRole.CODE, RoleAssignmentRoleType.RESOURCE))
                .isEqualTo(1);

        assertThat(roleAssignmentCount(masha.getUsername(), MemberRole.CODE, RoleAssignmentRoleType.RESOURCE))
                .isEqualTo(1);
        assertThat(roleAssignmentCount(masha.getUsername(), EditorRole.CODE, RoleAssignmentRoleType.RESOURCE))
                .isEqualTo(1);
        assertThat(roleAssignmentCount(masha.getUsername(), IsolationRole.CODE, RoleAssignmentRoleType.ROW_LEVEL))
                .isEqualTo(1);
        assertThat(roleAssignmentCount(masha.getUsername(), OwnArticlesRole.CODE, RoleAssignmentRoleType.ROW_LEVEL))
                .isEqualTo(1);
        assertThat(roleAssignmentCount(masha.getUsername(), UiMinimalRole.CODE, RoleAssignmentRoleType.RESOURCE))
                .isEqualTo(1);

        assertThat(agentMembershipCount(office.getId())).isEqualTo(1);
        Membership agentMembership = loadAgentMembership(office.getId());
        assertThat(agentMembership.getRole()).isEqualTo(MembershipRole.AUTHOR);
        User agentUser = agentMembership.getUser();
        assertThat(agentUser.getKind()).isEqualTo(UserKind.AGENT);
        assertThat(agentUser.getUsername()).isEqualTo(AgentIdentityService.agentUsername(office));
    }

    private long agentMembershipCount(UUID officeId) {
        return dataManager.loadValue(
                        "select count(m) from editlab_Membership m "
                                + "where m.office.id = :officeId and m.user.kind = :kind",
                        Long.class)
                .parameter("officeId", officeId)
                .parameter("kind", UserKind.AGENT.getId())
                .one();
    }

    private Membership loadAgentMembership(UUID officeId) {
        return dataManager.load(Membership.class)
                .query("select m from editlab_Membership m join fetch m.user "
                        + "where m.office.id = :officeId and m.user.kind = :kind")
                .parameter("officeId", officeId)
                .parameter("kind", UserKind.AGENT.getId())
                .one();
    }

    private EditorialOffice loadOffice(String slug) {
        return dataManager.load(EditorialOffice.class)
                .query("select o from editlab_EditorialOffice o where o.slug = :slug")
                .parameter("slug", slug)
                .optional()
                .orElse(null);
    }

    private User loadUser(String username) {
        return dataManager.load(User.class)
                .query("select u from editlab_User u where u.username = :username")
                .parameter("username", username)
                .optional()
                .orElse(null);
    }

    private long countOffices(String slug) {
        return dataManager.loadValue(
                        "select count(o) from editlab_EditorialOffice o where o.slug = :slug",
                        Long.class)
                .parameter("slug", slug)
                .one();
    }

    private long countOfficeSettings(UUID officeId) {
        return dataManager.loadValue(
                        "select count(s) from editlab_OfficeSettings s where s.office.id = :officeId",
                        Long.class)
                .parameter("officeId", officeId)
                .one();
    }

    private long roleAssignmentCount(String username, String roleCode, String roleType) {
        return dataManager.loadValue(
                        "select count(r) from sec_RoleAssignmentEntity r "
                                + "where r.username = :username and r.roleCode = :roleCode "
                                + "and r.roleType = :roleType",
                        Long.class)
                .parameter("username", username)
                .parameter("roleCode", roleCode)
                .parameter("roleType", roleType)
                .one();
    }

    private long membershipCount(String username, UUID officeId) {
        return dataManager.loadValue(
                        "select count(m) from editlab_Membership m "
                                + "where m.user.username = :username and m.office.id = :officeId",
                        Long.class)
                .parameter("username", username)
                .parameter("officeId", officeId)
                .one();
    }

    private MembershipRole membershipRole(String username, UUID officeId) {
        Membership membership = dataManager.load(Membership.class)
                .query("select m from editlab_Membership m "
                        + "where m.user.username = :username and m.office.id = :officeId")
                .parameter("username", username)
                .parameter("officeId", officeId)
                .one();
        return membership.getRole();
    }
}