// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.validation.CustomValidationException;
import io.jmix.data.PersistenceHints;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@TestPropertySource(properties = "editorial.onboarding.public-base-url=https://example.test")
class InviteServiceTest {

    private static final Pattern URL_SAFE = Pattern.compile("^[A-Za-z0-9_-]+$");

    @Autowired
    InviteService inviteService;

    @Autowired
    DataManager dataManager;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private final List<Invite> invites = new ArrayList<>();
    private final List<ModelConnection> modelConnections = new ArrayList<>();
    private final List<LlmConnection> llmConnections = new ArrayList<>();
    private final List<EditorialOffice> offices = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (Invite invite : invites) {
            if (invite.getId() != null) {
                jdbcTemplate.update("delete from EDITLAB_INVITE where ID = ?", invite.getId());
            }
        }
        invites.clear();
        for (ModelConnection mc : modelConnections) {
            removeModelConnection(mc);
        }
        modelConnections.clear();
        for (EditorialOffice office : offices) {
            dataManager.load(EditorialOffice.class).id(office.getId()).optional()
                    .ifPresent(o -> dataManager.save(new SaveContext()
                            .removing(o)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
        }
        offices.clear();
        for (LlmConnection llm : llmConnections) {
            if (llm.getId() != null) {
                jdbcTemplate.update("delete from LLM_MODEL_CONNECTION where ID = ?", llm.getId());
            }
        }
        llmConnections.clear();
    }

    @Test
    void generatedTokenIsUniqueUrlSafeAndLongEnough() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            String token = inviteService.generateToken();
            assertThat(token).hasSizeGreaterThanOrEqualTo(43);
            assertThat(URL_SAFE.matcher(token)).matches();
            assertThat(tokens.add(token)).isTrue();
        }
    }

    @Test
    void buildInviteLinkUsesConfiguredBaseUrl() {
        String token = inviteService.generateToken();
        assertThat(inviteService.buildInviteLink(token))
                .isEqualTo("https://example.test/invite/" + token);
    }

    @Test
    void savingInviteAssignsTokenOnFirstPersist() {
        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        invite = dataManager.save(invite);
        invites.add(invite);

        assertThat(invite.getToken()).isNotBlank();
        assertThat(invite.getToken().length()).isGreaterThanOrEqualTo(43);
    }

    @Test
    void rejectsOfficeScopedModelConnection() {
        EditorialOffice office = createOffice("invite-byok-" + System.nanoTime());
        ModelConnection byok = trackModelConnection(office, trackLlm("byok-" + System.nanoTime()), true);

        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        invite.setModelConnection(byok);

        assertThatThrownBy(() -> dataManager.save(invite))
                .isInstanceOf(CustomValidationException.class)
                .hasMessageContaining("платформенным");
    }

    @Test
    void acceptsPlatformModelConnection() {
        ModelConnection platform = trackModelConnection(null, trackLlm("platform-" + System.nanoTime()), true);

        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(1);
        invite.setUsedCount(0);
        invite.setModelConnection(platform);
        invite = dataManager.save(invite);
        invites.add(invite);

        assertThat(invite.getModelConnection().getId()).isEqualTo(platform.getId());
    }

    @Test
    void allowsUsedCountIncrementWhenPlatformModelConnectionWasDeactivated() {
        ModelConnection platform = trackModelConnection(null, trackLlm("deact-platform-" + System.nanoTime()), true);

        Invite invite = dataManager.create(Invite.class);
        invite.setMaxUses(5);
        invite.setUsedCount(0);
        invite.setModelConnection(platform);
        Invite saved = dataManager.save(invite);
        invites.add(saved);

        platform.setActive(false);
        dataManager.save(platform);

        saved.setUsedCount(1);
        Invite updated = dataManager.save(saved);
        invites.add(updated);

        assertThat(updated.getUsedCount()).isEqualTo(1);
    }

    @Test
    void rejectsTokenChangeOnUpdate() {
        Invite created = dataManager.create(Invite.class);
        created.setMaxUses(1);
        created.setUsedCount(0);
        Invite saved = dataManager.save(created);
        invites.add(saved);

        saved.setToken("tampered-token-value-should-not-persist-in-database");

        assertThatThrownBy(() -> dataManager.save(saved))
                .isInstanceOf(CustomValidationException.class)
                .hasMessageContaining("Токен");
    }

    private EditorialOffice createOffice(String slug) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Invite test " + slug);
        office.setSlug(slug);
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private LlmConnection trackLlm(String codePrefix) {
        LlmConnection llm = dataManager.create(LlmConnection.class);
        llm.setCode(codePrefix);
        llm.setName("Invite test LLM");
        llm.setEnabled(true);
        llm.setProvider(LlmProviders.OPENAI_COMPATIBLE);
        llm.setPurpose(LlmConnectionPurpose.CHAT);
        llm.setApiKey("sk-invite-test-not-real");
        llm.setChatModel("gpt-4o-mini");
        llm = dataManager.save(llm);
        llmConnections.add(llm);
        return llm;
    }

    private ModelConnection trackModelConnection(EditorialOffice office, LlmConnection llm, boolean active) {
        ModelConnection mc = dataManager.create(ModelConnection.class);
        mc.setOffice(office);
        mc.setLlmConnection(llm);
        mc.setActive(active);
        mc = dataManager.save(mc);
        modelConnections.add(mc);
        return mc;
    }

    private void removeModelConnection(ModelConnection mc) {
        if (mc.getId() == null) {
            return;
        }
        dataManager.load(ModelConnection.class).id(mc.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }
}