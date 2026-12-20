// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Purpose;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class ConnectionResolverTest {

    @Autowired
    ConnectionResolver connectionResolver;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    private final List<EditorialOffice> offices = new ArrayList<>();
    private final List<ModelConnection> modelConnections = new ArrayList<>();
    private final List<LlmConnection> llmConnections = new ArrayList<>();
    private final List<OfficeSettings> officeSettings = new ArrayList<>();

    @AfterEach
    void tearDown() {
        TestEventCleanup.deleteForOffices(dataManager, offices);
        for (OfficeSettings settings : officeSettings) {
            remove(settings);
        }
        for (ModelConnection mc : modelConnections) {
            removeModelConnection(mc);
        }
        for (EditorialOffice office : offices) {
            remove(office);
        }
        systemAuthenticator.runWithSystem(() -> {
            for (LlmConnection llm : llmConnections) {
                if (llm.getId() != null) {
                    dataManager.load(LlmConnection.class).id(llm.getId()).optional().ifPresent(loaded ->
                            dataManager.save(new SaveContext()
                                    .removing(loaded)
                                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
                }
            }
        });
        offices.clear();
        modelConnections.clear();
        llmConnections.clear();
        officeSettings.clear();
    }

    @Test
    void officeScopedDefaultWinsOverOlderByokAndPlatform() throws LlmException {
        EditorialOffice office = trackOffice();
        LlmConnection platformLlm = trackLlm("platform", true);
        ModelConnection platform = trackModelConnection(null, platformLlm, true, t(1));

        LlmConnection olderLlm = trackLlm("byok-old", true);
        ModelConnection olderByok = trackModelConnection(office, olderLlm, true, t(2));

        LlmConnection newerLlm = trackLlm("byok-new", true);
        ModelConnection newerByok = trackModelConnection(office, newerLlm, true, t(3));

        trackOfficeSettings(office, newerByok);

        ResolvedConnection resolved =
                connectionResolver.resolve(office.getId(), Purpose.CHECK, ModelHint.DEFAULT);
        assertThat(resolved.modelConnection().getId()).isEqualTo(newerByok.getId());
        assertThat(resolved.ownKey()).isTrue();
        assertThat(resolved.modelConnection().getId()).isNotEqualTo(platform.getId());
        assertThat(resolved.modelConnection().getId()).isNotEqualTo(olderByok.getId());
    }

    @Test
    void oldestEligibleByokWinsWithoutOfficeScopedDefault() throws LlmException {
        EditorialOffice office = trackOffice();
        trackModelConnection(null, trackLlm("plat", true), true, t(1));

        ModelConnection older = trackModelConnection(office, trackLlm("old", true), true, t(2));
        trackModelConnection(office, trackLlm("new", true), true, t(3));

        ResolvedConnection resolved =
                connectionResolver.resolve(office.getId(), Purpose.WRITING, null);
        assertThat(resolved.modelConnection().getId()).isEqualTo(older.getId());
        assertThat(resolved.ownKey()).isTrue();
    }

    @Test
    void platformFallbackWhenNoOfficeConnections() throws LlmException {
        EditorialOffice office = trackOffice();
        LlmConnection firstLlm = trackLlm("p1", true);
        ModelConnection first = trackModelConnection(null, firstLlm, true, t(1));
        trackModelConnection(null, trackLlm("p2", true), true, t(2));

        ResolvedConnection resolved =
                connectionResolver.resolve(office.getId(), Purpose.CHAT, ModelHint.STRONG);
        assertThat(resolved.modelConnection().getId()).isEqualTo(first.getId());
        assertThat(resolved.ownKey()).isFalse();
    }

    @Test
    void skipsInactiveModelConnection() throws LlmException {
        EditorialOffice office = trackOffice();
        trackModelConnection(office, trackLlm("inactive", true), false, t(1));
        ModelConnection active =
                trackModelConnection(office, trackLlm("active", true), true, t(2));

        ResolvedConnection resolved = connectionResolver.resolve(office.getId(), Purpose.CHECK, null);
        assertThat(resolved.modelConnection().getId()).isEqualTo(active.getId());
    }

    @Test
    void skipsDisabledLlmConnection() throws LlmException {
        EditorialOffice office = trackOffice();
        trackModelConnection(office, trackLlm("disabled", false), true, t(1));
        ModelConnection active =
                trackModelConnection(office, trackLlm("enabled", true), true, t(2));

        ResolvedConnection resolved = connectionResolver.resolve(office.getId(), Purpose.CHECK, null);
        assertThat(resolved.modelConnection().getId()).isEqualTo(active.getId());
    }

    @Test
    void throwsWhenNoEligibleConnection() {
        EditorialOffice office = trackOffice();
        assertThatThrownBy(() -> connectionResolver.resolve(office.getId(), Purpose.CHECK, null))
                .isInstanceOf(LlmException.class)
                .satisfies(ex -> assertThat(((LlmException) ex).getCode())
                        .isEqualTo(DefaultConnectionResolver.CONNECTION_NOT_CONFIGURED));
    }

    @Test
    void officeDefaultPointingAtPlatformRowWhenNoByok() throws LlmException {
        EditorialOffice office = trackOffice();
        LlmConnection olderPlatformLlm = trackLlm("plat-old", true);
        trackModelConnection(null, olderPlatformLlm, true, t(1));

        LlmConnection defaultPlatformLlm = trackLlm("plat-default", true);
        ModelConnection defaultPlatform = trackModelConnection(null, defaultPlatformLlm, true, t(2));
        trackOfficeSettings(office, defaultPlatform);

        ResolvedConnection resolved = connectionResolver.resolve(office.getId(), Purpose.CHECK, null);
        assertThat(resolved.modelConnection().getId()).isEqualTo(defaultPlatform.getId());
        assertThat(resolved.ownKey()).isFalse();
    }

    @Test
    void platformTieBreakUsesCreatedDateThenId() throws LlmException {
        EditorialOffice office = trackOffice();
        ModelConnection first = trackModelConnection(null, trackLlm("a", true), true, t(10));
        trackModelConnection(null, trackLlm("b", true), true, t(20));

        ResolvedConnection resolved = connectionResolver.resolve(office.getId(), Purpose.CHECK, null);
        assertThat(resolved.modelConnection().getId()).isEqualTo(first.getId());
    }

    private EditorialOffice trackOffice() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Resolver office " + System.nanoTime());
        office.setSlug("resolver-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private LlmConnection trackLlm(String suffix, boolean enabled) {
        LlmConnection connection = systemAuthenticator.withSystem(() -> {
            LlmConnection created = dataManager.create(LlmConnection.class);
            created.setCode(suffix + "-" + System.nanoTime());
            created.setName("LLM " + suffix);
            created.setEnabled(enabled);
            created.setProvider(LlmProviders.OPENAI_COMPATIBLE);
            created.setPurpose(LlmConnectionPurpose.CHAT);
            created.setApiKey("sk-test-key-not-real");
            created.setChatModel("gpt-4o-mini");
            return dataManager.save(created);
        });
        llmConnections.add(connection);
        return connection;
    }

    private ModelConnection trackModelConnection(
            EditorialOffice office, LlmConnection llm, boolean active, OffsetDateTime createdDate) {
        ModelConnection mc = dataManager.create(ModelConnection.class);
        mc.setOffice(office);
        mc.setLlmConnection(llm);
        mc.setActive(active);
        mc = dataManager.save(mc);
        if (createdDate != null) {
            mc.setCreatedDate(createdDate);
            mc = dataManager.save(mc);
        }
        modelConnections.add(mc);
        return mc;
    }

    private void trackOfficeSettings(EditorialOffice office, ModelConnection defaultConnection) {
        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setDefaultModelConnection(defaultConnection);
        settings = dataManager.save(settings);
        officeSettings.add(settings);
    }

    private static OffsetDateTime t(int day) {
        return OffsetDateTime.parse("2026-01-" + String.format("%02d", day) + "T12:00:00+03:00");
    }

    private void removeModelConnection(ModelConnection mc) {
        if (mc == null || mc.getId() == null) {
            return;
        }
        dataManager.load(ModelConnection.class).id(mc.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }

    private void remove(Object entity) {
        if (entity == null) {
            return;
        }
        if (entity instanceof com.digitilius.editoriallab.entity.BasicEntity basic && basic.getId() != null) {
            dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                    dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
        }
    }
}