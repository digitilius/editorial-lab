// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.llm.LlmException;
import com.digitilius.editoriallab.llm.PromptNotApprovedException;
import com.digitilius.editoriallab.llm.PromptRegistry;
import com.digitilius.editoriallab.llm.PromptTemplateRenderTestSupport;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "main.datasource.url=jdbc:hsqldb:mem:platform_prompt_seeder_it;DB_CLOSE_DELAY=-1"
})
class PlatformCheckPromptSeederIntegrationTest {

    // Same pattern as PromptTemplateRenderer (package-private); duplicated here for placeholder assertions.
    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*\\}\\}");

    @Autowired
    PlatformCheckPromptSeeder seeder;

    @Autowired
    DataManager dataManager;

    @Autowired
    PromptRegistry promptRegistry;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void applicationStartupSeedsFourPlatformPrompts() {
        List<Prompt> checkPlatform = loadAllPlatformPrompts().stream()
                .filter(p -> p.getPurpose() == PromptPurpose.CHECK)
                .toList();
        assertThat(checkPlatform)
                .extracting(Prompt::getCode)
                .containsExactlyInAnyOrderElementsOf(
                        PlatformCheckPromptCatalog.ALL.stream()
                                .map(PlatformCheckPromptDefinition::code)
                                .collect(Collectors.toSet()));
        assertThat(checkPlatform).hasSize(4);
        for (Prompt prompt : checkPlatform) {
            assertThat(prompt.getOffice()).isNull();
            List<PromptVersion> versions = loadVersions(prompt.getId());
            assertThat(versions).hasSize(1);
            PromptVersion v1 = versions.getFirst();
            assertThat(v1.getNumber()).isEqualTo(1);
            assertThat(v1.getStatus()).isEqualTo(PromptStatus.APPROVED);
            assertThat(v1.getAuthor()).isNull();
            assertThat(v1.getApprovedAt()).isNotNull();
        }
    }

    @Test
    void ensureAllIsIdempotent() {
        Map<String, String> textsBefore = snapshotApprovedTexts();
        seeder.ensureAll();
        seeder.ensureAll();
        assertThat(snapshotApprovedTexts()).isEqualTo(textsBefore);
        assertThat(loadAllPlatformPrompts().stream()
                        .filter(p -> p.getPurpose() == PromptPurpose.CHECK)
                        .toList())
                .hasSize(4);
    }

    @Test
    void existingVersionOfAnyStatusPreventsInsert() {
        Prompt existing = loadPlatformPrompt("check.style_stamps");
        assertThat(existing).isNotNull();
        deletePromptAndVersions(existing);

        Prompt manual = dataManager.create(Prompt.class);
        manual.setCode("check.style_stamps");
        manual.setPurpose(PromptPurpose.CHECK);
        manual.setCheckType(CheckType.STYLE);
        manual.setDescription("manual");
        manual.setOffice(null);
        manual = dataManager.save(manual);

        String distinctive = "DRAFT-ONLY-TEXT-{{blocks}}-{{stamps}}";
        PromptVersion draft = dataManager.create(PromptVersion.class);
        draft.setPrompt(manual);
        draft.setNumber(1);
        draft.setText(distinctive);
        draft.setStatus(PromptStatus.DRAFT);
        dataManager.save(draft);

        try {
            seeder.ensureAll();

            assertThat(loadVersions(manual.getId())).hasSize(1);
            PromptVersion only = loadVersions(manual.getId()).getFirst();
            assertThat(only.getStatus()).isEqualTo(PromptStatus.DRAFT);
            assertThat(only.getText()).isEqualTo(distinctive);
            assertThat(dataManager.loadValue(
                            "select count(pv) from editlab_PromptVersion pv "
                                    + "where pv.prompt.id = :promptId and pv.status = :status",
                            Long.class)
                    .parameter("promptId", manual.getId())
                    .parameter("status", PromptStatus.APPROVED.getId())
                    .one())
                    .isZero();
        } finally {
            // Restore the seeded state for the other tests of this class (they share one database).
            deletePromptAndVersions(loadPlatformPrompt("check.style_stamps"));
            seeder.ensureAll();
        }
    }

    @Test
    void promptRegistryResolvesAllFourForArbitraryOffice() throws PromptNotApprovedException {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Seeder registry office");
        office.setSlug("platform-prompt-seeder-" + System.nanoTime());
        office = dataManager.save(office);

        for (PlatformCheckPromptDefinition definition : PlatformCheckPromptCatalog.ALL) {
            PromptVersion approved = promptRegistry.approved(definition.code(), office.getId());
            String expected = PlatformCheckPromptSeeder.loadClasspathUtf8(definition.resourcePath());
            assertThat(approved.getText().trim()).isEqualTo(expected);
        }

        dataManager.save(new SaveContext()
                .removing(office)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    @Test
    void approvedVersionsContainOnlyDeclaredPlaceholders() throws LlmException, PromptNotApprovedException {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Placeholder office");
        office.setSlug("platform-prompt-placeholder-" + System.nanoTime());
        office = dataManager.save(office);
        try {
            for (PlatformCheckPromptDefinition definition : PlatformCheckPromptCatalog.ALL) {
                PromptVersion version = promptRegistry.approved(definition.code(), office.getId());
                Set<String> found = extractPlaceholders(version.getText());
                assertThat(found).isEqualTo(definition.variableNames());

                Map<String, Object> vars = new HashMap<>();
                for (String name : definition.variableNames()) {
                    vars.put(name, "dummy-" + name);
                }
                String rendered = PromptTemplateRenderTestSupport.render(version.getText(), vars);
                assertThat(rendered).doesNotContain("{{");
            }
        } finally {
            dataManager.save(new SaveContext()
                    .removing(office)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        }
    }

    private Map<String, String> snapshotApprovedTexts() {
        Map<String, String> map = new HashMap<>();
        for (PlatformCheckPromptDefinition definition : PlatformCheckPromptCatalog.ALL) {
            Prompt prompt = loadPlatformPrompt(definition.code());
            PromptVersion version = dataManager.load(PromptVersion.class)
                    .query("select pv from editlab_PromptVersion pv "
                            + "where pv.prompt.id = :promptId and pv.status = :status")
                    .parameter("promptId", prompt.getId())
                    .parameter("status", PromptStatus.APPROVED.getId())
                    .one();
            map.put(definition.code(), version.getText());
        }
        return map;
    }

    private List<Prompt> loadAllPlatformPrompts() {
        return dataManager.load(Prompt.class)
                .query("select p from editlab_Prompt p where p.office is null")
                .list();
    }

    private Prompt loadPlatformPrompt(String code) {
        return dataManager.load(Prompt.class)
                .query("select p from editlab_Prompt p where p.code = :code and p.office is null")
                .parameter("code", code)
                .optional()
                .orElse(null);
    }

    private List<PromptVersion> loadVersions(UUID promptId) {
        return dataManager.load(PromptVersion.class)
                .query("select pv from editlab_PromptVersion pv where pv.prompt.id = :promptId")
                .parameter("promptId", promptId)
                .list();
    }

    private void deletePromptAndVersions(Prompt prompt) {
        jdbcTemplate.update("delete from EDITLAB_PROMPT_VERSION where PROMPT_ID = ?", prompt.getId());
        jdbcTemplate.update("delete from EDITLAB_PROMPT where ID = ?", prompt.getId());
    }

    private static Set<String> extractPlaceholders(String template) {
        Set<String> names = new HashSet<>();
        Matcher matcher = PLACEHOLDER.matcher(template);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }
}