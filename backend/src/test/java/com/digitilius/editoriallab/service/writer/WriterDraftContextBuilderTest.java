// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.writer;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class WriterDraftContextBuilderTest {

    @Autowired
    WriterDraftContextBuilder contextBuilder;

    @Autowired
    DataManager dataManager;

    private final List<EditorialOffice> offices = new ArrayList<>();

    @Test
    void draftAndDestampVarsContainAttachedStyleguide() throws Exception {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Writer style office");
        office.setSlug("writer-style-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        Styleguide guide = dataManager.create(Styleguide.class);
        guide.setName("Voice");
        guide.setContent("WRITER_STYLE_MARKER");
        guide = dataManager.save(guide);

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setStyleguides(new ArrayList<>(List.of(guide)));
        dataManager.save(settings);

        LlmRequest<JsonNode> draft = contextBuilder.buildDraftRequest(UUID.randomUUID(), office.getId());
        assertThat(draft.vars().get("style")).asString().contains("WRITER_STYLE_MARKER");

        String innerDoc =
                """
                {"type":"doc","attrs":{"schemaVersion":1},"content":[{"type":"paragraph","attrs":{"blockId":"b_test000001"},"content":[{"type":"text","text":"x"}]}]}
                """;
        JsonNode docRoot = new ObjectMapper().readTree(innerDoc);
        LlmRequest<JsonNode> destamp = contextBuilder.buildDestampRequest(docRoot, office.getId());
        assertThat(destamp.vars().get("style")).asString().contains("WRITER_STYLE_MARKER");

        LlmRequest<JsonNode> noOffice = contextBuilder.buildDraftRequest(UUID.randomUUID(), null);
        assertThat(noOffice.vars().get("style")).isEqualTo("");
    }

    @Test
    void draftVarsSkipInactiveAndUnattachedStyleguides() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Writer style office 2");
        office.setSlug("writer-style2-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        Styleguide own = saveGuide("Own", "OWN_WRITER_MARKER", true, office);
        Styleguide inactive = saveGuide("Inactive", "INACTIVE_WRITER_MARKER", false, null);
        saveGuide("Unattached", "UNATTACHED_WRITER_MARKER", true, null);

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setStyleguides(new ArrayList<>(List.of(own, inactive)));
        dataManager.save(settings);

        LlmRequest<JsonNode> draft = contextBuilder.buildDraftRequest(UUID.randomUUID(), office.getId());
        assertThat(draft.vars().get("style")).asString()
                .contains("OWN_WRITER_MARKER")
                .doesNotContain("INACTIVE_WRITER_MARKER")
                .doesNotContain("UNATTACHED_WRITER_MARKER");
    }

    private Styleguide saveGuide(String name, String content, boolean active, EditorialOffice office) {
        Styleguide guide = dataManager.create(Styleguide.class);
        guide.setName(name);
        guide.setContent(content);
        guide.setActive(active);
        guide.setOffice(office);
        return dataManager.save(guide);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        offices.forEach(office -> dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(o ->
                dataManager.save(new SaveContext().removing(o).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        offices.clear();
    }
}