// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.PersistenceHints;
import online.digitilius.llmconnection.entity.LlmConnection;
import online.digitilius.llmconnection.entity.LlmConnectionPurpose;
import online.digitilius.llmconnection.entity.LlmProviders;
import online.digitilius.llmconnection.runtime.LlmConnectionSnapshot;
import online.digitilius.llmconnection.service.LlmConnectionResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class ModelConnectionServiceTest {

    private static final String SECRET_KEY = "sk-byok-service-test-key-9abcdef";

    @Autowired
    ModelConnectionService modelConnectionService;

    @Autowired
    DataManager dataManager;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    @Autowired
    LlmConnectionResolver llmConnectionResolver;

    @Autowired
    JdbcTemplate jdbcTemplate;

    private final List<EditorialOffice> offices = new ArrayList<>();
    private final List<ModelConnection> modelConnections = new ArrayList<>();
    private final List<LlmConnection> llmConnections = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (EditorialOffice cleanupOffice : offices) {
            List<UUID> llmIds = jdbcTemplate.queryForList(
                    "select LLM_CONNECTION_ID from EDITLAB_MODEL_CONNECTION where OFFICE_ID = ?",
                    UUID.class, cleanupOffice.getId());
            jdbcTemplate.update("delete from EDITLAB_MODEL_CONNECTION where OFFICE_ID = ?", cleanupOffice.getId());
            for (UUID llmId : llmIds) {
                jdbcTemplate.update("delete from LLM_MODEL_CONNECTION where ID = ?", llmId);
            }
        }
        TestEventCleanup.deleteForOffices(dataManager, offices);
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
    }

    @Test
    void getCurrentForOfficeReturnsNewestActive() {
        EditorialOffice office = trackOffice();
        trackModelConnection(office, trackLlm("older"), true, t(2));
        ModelConnection newer = trackModelConnection(office, trackLlm("newer"), true, t(5));

        Optional<ModelConnectionReadModel> current =
                modelConnectionService.getCurrentForOffice(office.getId());

        assertThat(current).isPresent();
        assertThat(current.get().id()).isEqualTo(newer.getId());
    }

    @Test
    void putCreatesAndUpdatesOfficeConnection() {
        EditorialOffice office = trackOffice();
        ModelConnectionPutCommand create = new ModelConnectionPutCommand(
                LlmProviders.OPENAI_COMPATIBLE,
                "gpt-4o-mini",
                URI.create("https://api.example.test/v1"),
                SECRET_KEY,
                true);
        ModelConnectionReadModel created = modelConnectionService.putForOffice(office.getId(), create);
        assertThat(created.model()).isEqualTo("gpt-4o-mini");
        assertThat(created.apiKeyMasked()).doesNotContain(SECRET_KEY);

        ModelConnectionPutCommand update = new ModelConnectionPutCommand(
                LlmProviders.OPENROUTER,
                "anthropic/claude-3-haiku",
                null,
                null,
                true);
        ModelConnectionReadModel updated = modelConnectionService.putForOffice(office.getId(), update);
        assertThat(updated.id()).isEqualTo(created.id());
        assertThat(updated.provider()).isEqualTo(LlmProviders.OPENROUTER);
        assertThat(updated.model()).isEqualTo("anthropic/claude-3-haiku");

        systemAuthenticator.runWithSystem(() -> {
            LlmConnectionSnapshot snapshot = llmConnectionResolver.resolve(
                    dataManager.load(ModelConnection.class).id(created.id()).one().getLlmConnection().getId());
            assertThat(snapshot.apiKey()).isEqualTo(SECRET_KEY);
        });
    }

    @Test
    void deactivateSetsHostAndLlmDisabled() {
        EditorialOffice office = trackOffice();
        ModelConnectionReadModel created = modelConnectionService.putForOffice(office.getId(),
                new ModelConnectionPutCommand(
                        LlmProviders.OPENAI_COMPATIBLE, "gpt-4o-mini", null, SECRET_KEY, true));

        modelConnectionService.putForOffice(office.getId(),
                new ModelConnectionPutCommand(
                        LlmProviders.OPENAI_COMPATIBLE, "gpt-4o-mini", null, null, false));

        assertThat(modelConnectionService.getCurrentForOffice(office.getId())).isEmpty();

        ModelConnection stored = dataManager.load(ModelConnection.class).id(created.id()).one();
        assertThat(stored.getActive()).isFalse();
        systemAuthenticator.runWithSystem(() -> {
            LlmConnection llm = dataManager.load(LlmConnection.class).id(stored.getLlmConnection().getId()).one();
            assertThat(llm.getEnabled()).isFalse();
        });
    }

    @Test
    void maskRulesAndResidencyFlags() {
        assertThat(ApiKeyMasker.mask("short")).isEqualTo("••••••••");
        assertThat(ApiKeyMasker.mask("12345678")).isEqualTo("••••5678");
        assertThat(LlmProviderDataResidency.dataLeavesRussia(LlmProviders.OPENAI_COMPATIBLE)).isTrue();
        assertThat(LlmProviderDataResidency.dataLeavesRussia("unknown-provider")).isTrue();
    }

    @Test
    void storesEncryptedApiKeyNotPlaintext() {
        EditorialOffice office = trackOffice();
        ModelConnectionReadModel saved = modelConnectionService.putForOffice(office.getId(),
                new ModelConnectionPutCommand(
                        LlmProviders.OPENAI_COMPATIBLE, "gpt-4o-mini", null, SECRET_KEY, true));

        Map<String, Object> row = systemAuthenticator.withSystem(() -> jdbcTemplate.queryForMap(
                "select API_KEY from LLM_MODEL_CONNECTION where ID = ?",
                dataManager.load(ModelConnection.class).id(saved.id()).one().getLlmConnection().getId()));
        Object stored = row.get("API_KEY");
        assertThat(stored).isNotNull();
        assertThat(stored.toString()).isNotEqualTo(SECRET_KEY);
    }

    private EditorialOffice trackOffice() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("BYOK office " + System.nanoTime());
        office.setSlug("byok-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private LlmConnection trackLlm(String suffix) {
        LlmConnection connection = systemAuthenticator.withSystem(() -> {
            LlmConnection created = dataManager.create(LlmConnection.class);
            created.setCode(suffix + "-" + System.nanoTime());
            created.setName("LLM " + suffix);
            created.setEnabled(true);
            created.setProvider(LlmProviders.OPENAI_COMPATIBLE);
            created.setPurpose(LlmConnectionPurpose.CHAT);
            created.setApiKey("sk-track-" + suffix);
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

    private static OffsetDateTime t(int day) {
        return OffsetDateTime.parse("2026-03-" + String.format("%02d", day) + "T12:00:00+03:00");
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
        if (entity instanceof com.digitilius.editoriallab.entity.BasicEntity basic && basic.getId() != null) {
            dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                    dataManager.save(new SaveContext()
                            .removing(loaded)
                            .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
        }
    }
}