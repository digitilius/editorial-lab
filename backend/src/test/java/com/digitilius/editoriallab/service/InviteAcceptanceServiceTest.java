// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.invite.PublicInviteStatus;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.entity.InviteRedemption;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.OnboardingState;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserKind;
import com.digitilius.editoriallab.entity.WorkMode;
import com.digitilius.editoriallab.security.EditorRole;
import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.security.OwnArticlesRole;
import com.digitilius.editoriallab.security.UiMinimalRole;
import com.digitilius.editoriallab.service.InviteAcceptanceService.AcceptInviteResult;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class InviteAcceptanceServiceTest {

    private static final String PASSWORD = "invite-pass-12345";

    @Autowired
    InviteAcceptanceService inviteAcceptanceService;

    @Autowired
    InviteService inviteService;

    @Autowired
    DataManager dataManager;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    AuthenticationManager authenticationManager;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private final List<String> usernames = new ArrayList<>();

    private final List<UUID> officeIds = new ArrayList<>();
    private final List<Invite> invites = new ArrayList<>();
    private final List<ModelConnection> modelConnections = new ArrayList<>();
    private final List<LlmConnection> llmConnections = new ArrayList<>();

    @AfterEach
    void tearDown() {
        if (!officeIds.isEmpty()) {
            TestEventCleanup.deleteForOfficeIds(dataManager, officeIds);
        }
        for (UUID officeId : officeIds) {
            jdbcTemplate.update("update EDITLAB_EDITORIAL_OFFICE set DEMO_ARTICLE_ID = null where ID = ?", officeId);
            jdbcTemplate.update("update EDITLAB_ARTICLE set CURRENT_VERSION_ID = null where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("update EDITLAB_USER set DEFAULT_OFFICE_ID = null where DEFAULT_OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_CHECK_RUN where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_TEXT_VERSION where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_EVENT where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_ARTICLE where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_INVITE_REDEMPTION where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_OFFICE_SETTINGS where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_MEMBERSHIP where OFFICE_ID = ?", officeId);
            jdbcTemplate.update("delete from EDITLAB_EDITORIAL_OFFICE where ID = ?", officeId);
        }
        officeIds.clear();
        for (Invite invite : invites) {
            if (invite.getId() != null) {
                jdbcTemplate.update("delete from EDITLAB_INVITE_REDEMPTION where INVITE_ID = ?", invite.getId());
                jdbcTemplate.update("delete from EDITLAB_INVITE where ID = ?", invite.getId());
            }
        }
        invites.clear();
        for (ModelConnection mc : modelConnections) {
            if (mc.getId() != null) {
                jdbcTemplate.update("delete from EDITLAB_MODEL_CONNECTION where ID = ?", mc.getId());
            }
        }
        modelConnections.clear();
        for (LlmConnection llm : llmConnections) {
            if (llm.getId() != null) {
                jdbcTemplate.update("delete from LLM_MODEL_CONNECTION where ID = ?", llm.getId());
            }
        }
        llmConnections.clear();
        for (String username : usernames) {
            jdbcTemplate.update("delete from SEC_ROLE_ASSIGNMENT where USERNAME = ?", username);
            jdbcTemplate.update("delete from EDITLAB_USER where USERNAME = ?", username);
        }
        usernames.clear();
    }

    @Test
    void resolvePublicStatusBranches() {
        assertThat(inviteAcceptanceService.resolvePublicStatus("missing-token-xyz"))
                .isEqualTo(PublicInviteStatus.NOT_FOUND);

        Invite disabled = saveInvite(inv -> inv.setActive(false));
        assertThat(inviteAcceptanceService.resolvePublicStatus(disabled.getToken()))
                .isEqualTo(PublicInviteStatus.DISABLED);

        Invite expired = saveInvite(inv -> inv.setExpiresAt(OffsetDateTime.parse("2020-01-01T00:00:00Z")));
        assertThat(inviteAcceptanceService.resolvePublicStatus(expired.getToken()))
                .isEqualTo(PublicInviteStatus.EXPIRED);

        Invite exhausted = saveInvite(inv -> {
            inv.setMaxUses(1);
            inv.setUsedCount(1);
        });
        assertThat(inviteAcceptanceService.resolvePublicStatus(exhausted.getToken()))
                .isEqualTo(PublicInviteStatus.EXHAUSTED);

        Invite valid = saveInvite(inv -> inv.setMaxUses(2));
        assertThat(inviteAcceptanceService.resolvePublicStatus(valid.getToken()))
                .isEqualTo(PublicInviteStatus.VALID);
    }

    @Test
    void acceptUnknownTokenReturnsNotFound() {
        assertThatThrownBy(() -> inviteAcceptanceService.accept("no-such-token", "Anna", "a@example.com", PASSWORD))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(api.getCode()).isEqualTo(ErrorCode.NOT_FOUND);
                });
    }

    @Test
    void acceptDisabledExpiredAndExhaustedReturnGone() {
        Invite disabled = saveInvite(inv -> inv.setActive(false));
        assertGone(() -> inviteAcceptanceService.accept(
                disabled.getToken(), "Anna", uniqueEmail(), PASSWORD));

        Invite expired = saveInvite(inv -> inv.setExpiresAt(OffsetDateTime.parse("2020-01-01T00:00:00Z")));
        assertGone(() -> inviteAcceptanceService.accept(
                expired.getToken(), "Anna", uniqueEmail(), PASSWORD));

        Invite exhausted = saveInvite(inv -> {
            inv.setMaxUses(1);
            inv.setUsedCount(1);
        });
        assertGone(() -> inviteAcceptanceService.accept(
                exhausted.getToken(), "Anna", uniqueEmail(), PASSWORD));
    }

    @Test
    void acceptRejectsDuplicateEmailWithoutConsumingInvite() {
        String email = uniqueEmail();
        Invite invite = saveInvite(inv -> inv.setMaxUses(2));
        inviteAcceptanceService.accept(invite.getToken(), "First", email, PASSWORD);
        usernames.add(email.toLowerCase());
        trackOfficeFromRedemption(invite);

        Invite second = saveInvite(inv -> inv.setMaxUses(2));
        assertThatThrownBy(() -> inviteAcceptanceService.accept(
                second.getToken(), "Second", email, PASSWORD))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.CONFLICT));

        Invite reloaded = dataManager.load(Invite.class).id(second.getId()).one();
        assertThat(reloaded.getUsedCount()).isZero();
    }

    @Test
    void happyPathProvisionsOfficeUserAndDemoArticle() {
        ModelConnection platform = platformConnection();
        Invite invite = saveInvite(inv -> {
            inv.setMaxUses(1);
            inv.setMonthlyLimitRub(new BigDecimal("250.00"));
            inv.setDefaultWorkMode(WorkMode.TEAM);
            inv.setModelConnection(platform);
        });

        String email = uniqueEmail();
        AcceptInviteResult result = inviteAcceptanceService.accept(invite.getToken(), "  Маша  ", email, PASSWORD);
        assertThat(result.username()).isEqualTo(email.toLowerCase());

        User user = dataManager.load(User.class)
                .query("select u from editlab_User u where u.username = :username")
                .parameter("username", email.toLowerCase())
                .one();
        assertThat(user.getKind()).isEqualTo(UserKind.HUMAN);
        assertThat(user.getOnboardingState()).isEqualTo(OnboardingState.PENDING);
        assertThat(user.getFirstName()).isEqualTo("Маша");

        EditorialOffice office = dataManager.load(EditorialOffice.class)
                .id(result.officeId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("createdFromInvite", FetchPlan.BASE)
                        .add("demoArticle", FetchPlan.BASE))
                .one();
        officeIds.add(office.getId());
        assertThat(office.getCreatedFromInvite().getId()).isEqualTo(invite.getId());
        assertThat(office.getMonthlyLimitRub()).isEqualByComparingTo("250.00");
        assertThat(office.getWorkMode()).isEqualTo(WorkMode.TEAM);
        assertThat(office.getName()).startsWith("Редакция ");
        assertThat(office.getDemoArticle()).isNotNull();

        Membership membership = dataManager.load(Membership.class).id(result.membershipId()).one();
        assertThat(membership.getRole()).isEqualTo(MembershipRole.EDITOR);

        assertThat(roleAssignments(email.toLowerCase())).contains(
                MemberRole.CODE + ":" + RoleAssignmentRoleType.RESOURCE,
                EditorRole.CODE + ":" + RoleAssignmentRoleType.RESOURCE,
                IsolationRole.CODE + ":" + RoleAssignmentRoleType.ROW_LEVEL,
                OwnArticlesRole.CODE + ":" + RoleAssignmentRoleType.ROW_LEVEL,
                UiMinimalRole.CODE + ":" + RoleAssignmentRoleType.RESOURCE);

        OfficeSettings settings = dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", office.getId())
                .one();
        assertThat(settings.getEnabledChecks()).isEqualTo("typography,style");
        assertThat(settings.getDefaultModelConnection()).isNotNull();
        assertThat(settings.getDefaultModelConnection().getId()).isEqualTo(platform.getId());

        Article article = dataManager.load(Article.class)
                .id(result.demoArticleId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("currentVersion", FetchPlan.BASE))
                .one();
        assertThat(article.getTitle()).isEqualTo("Пример: как редактор видит замечания");
        assertThat(article.getCurrentVersion()).isNotNull();
        assertThat(article.getCurrentVersion().getNumber()).isEqualTo(1);
        assertThat(article.getWorkingDraftDirty()).isFalse();

        Invite reloadedInvite = dataManager.load(Invite.class).id(invite.getId()).one();
        assertThat(reloadedInvite.getUsedCount()).isEqualTo(1);
        assertThat(dataManager.load(InviteRedemption.class)
                .query("select r from editlab_InviteRedemption r where r.invite.id = :inviteId")
                .parameter("inviteId", invite.getId())
                .list()).hasSize(1);

        assertThat(passwordEncoder.matches(PASSWORD, user.getPassword())).isTrue();
        usernames.add(email.toLowerCase());

        Authentication auth = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(email.toLowerCase(), PASSWORD));
        assertThat(auth.isAuthenticated()).isTrue();
        assertThat(auth.getName()).isEqualTo(email.toLowerCase());
    }

    @Test
    void inactiveModelConnectionFallsBackToNullDefault() {
        ModelConnection platform = platformConnection();
        Invite invite = saveInvite(inv -> inv.setModelConnection(platform));
        platform.setActive(false);
        dataManager.save(platform);

        String email = uniqueEmail();
        AcceptInviteResult result = inviteAcceptanceService.accept(invite.getToken(), "Oleg", email, PASSWORD);
        trackOfficeById(result.officeId());

        OfficeSettings settings = dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", result.officeId())
                .one();
        assertThat(settings.getDefaultModelConnection()).isNull();
    }

    private void assertGone(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(InviteNotAvailableException.class);
    }

    private List<String> roleAssignments(String username) {
        return dataManager.load(RoleAssignmentEntity.class)
                .query("select r from sec_RoleAssignmentEntity r where r.username = :username")
                .parameter("username", username)
                .list()
                .stream()
                .map(r -> r.getRoleCode() + ":" + r.getRoleType())
                .toList();
    }

    private void trackOfficeFromRedemption(Invite invite) {
        dataManager.load(InviteRedemption.class)
                .query("select r from editlab_InviteRedemption r where r.invite.id = :inviteId")
                .parameter("inviteId", invite.getId())
                .list()
                .forEach(r -> officeIds.add(r.getOffice().getId()));
    }

    private void trackOfficeById(UUID officeId) {
        officeIds.add(officeId);
    }

    private Invite saveInvite(java.util.function.Consumer<Invite> customizer) {
        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        customizer.accept(invite);
        invite = dataManager.save(invite);
        invites.add(invite);
        return invite;
    }

    private ModelConnection platformConnection() {
        LlmConnection llm = dataManager.create(LlmConnection.class);
        llm.setCode("accept-llm-" + System.nanoTime());
        llm.setName("Accept test LLM");
        llm.setEnabled(true);
        llm.setProvider(LlmProviders.OPENAI_COMPATIBLE);
        llm.setPurpose(LlmConnectionPurpose.CHAT);
        llm.setApiKey("sk-accept-test");
        llm.setChatModel("gpt-4o-mini");
        llm = dataManager.save(llm);
        llmConnections.add(llm);

        ModelConnection mc = dataManager.create(ModelConnection.class);
        mc.setLlmConnection(llm);
        mc.setActive(true);
        mc = dataManager.save(mc);
        modelConnections.add(mc);
        return mc;
    }

    private static String uniqueEmail() {
        return "invitee-" + System.nanoTime() + "@example.com";
    }
}
