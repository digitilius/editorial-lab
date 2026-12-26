// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation.llm;

import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.llm.PromptNotApprovedException;
import com.digitilius.editoriallab.llm.PromptRegistry;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
    "main.datasource.url=jdbc:hsqldb:mem:platform_translation_prompt_seeder_it;DB_CLOSE_DELAY=-1"
})
class PlatformTranslationPromptSeederIntegrationTest {

    @Autowired
    PlatformTranslationPromptSeeder seeder;

    @Autowired
    DataManager dataManager;

    @Autowired
    PromptRegistry promptRegistry;

    @Test
    void startupSeedsThreeTranslationPromptsWithApprovedV1() {
        for (String code : List.of("translation.draft.full", "translation.draft.summary", "translation.revise")) {
            List<Prompt> prompts = dataManager.load(Prompt.class)
                    .query("select p from editlab_Prompt p where p.code = :code and p.office is null")
                    .parameter("code", code)
                    .list();
            assertThat(prompts).hasSize(1);
            assertThat(prompts.getFirst().getPurpose()).isEqualTo(PromptPurpose.TRANSLATION);
            long versionCount = dataManager.loadValue(
                            "select count(pv) from editlab_PromptVersion pv where pv.prompt.id = :promptId",
                            Long.class)
                    .parameter("promptId", prompts.getFirst().getId())
                    .one();
            assertThat(versionCount).isEqualTo(1);
        }
    }

    @Test
    void ensureAllIsIdempotent() throws PromptNotApprovedException {
        for (String code : List.of("translation.draft.full", "translation.draft.summary", "translation.revise")) {
            long before = dataManager.loadValue(
                            "select count(pv) from editlab_PromptVersion pv "
                                    + "where pv.prompt.code = :code and pv.prompt.office is null",
                            Long.class)
                    .parameter("code", code)
                    .one();
            seeder.ensureAll();
            seeder.ensureAll();
            long after = dataManager.loadValue(
                            "select count(pv) from editlab_PromptVersion pv "
                                    + "where pv.prompt.code = :code and pv.prompt.office is null",
                            Long.class)
                    .parameter("code", code)
                    .one();
            assertThat(after).isEqualTo(before);
            assertThat(promptRegistry.approved(code, UUID.randomUUID()).getText()).contains("{{");
        }
    }

    @Test
    void existingExtraVersionIsNotOverwritten() {
        Prompt prompt = loadPlatformPrompt("translation.draft.full");
        assertThat(prompt).isNotNull();
        long countBefore = loadVersions(prompt.getId()).size();
        assertThat(countBefore).isGreaterThanOrEqualTo(1);

        PromptVersion extra = dataManager.create(PromptVersion.class);
        extra.setPrompt(prompt);
        extra.setNumber((int) countBefore + 1);
        extra.setText("extra-translation-version-{{assistantNote}}");
        extra.setStatus(PromptStatus.DRAFT);
        PromptVersion savedExtra = dataManager.save(extra);

        seeder.ensureAll();

        assertThat(loadVersions(prompt.getId())).hasSize((int) countBefore + 1);
        UUID extraId = savedExtra.getId();
        assertThat(loadVersions(prompt.getId()).stream().anyMatch(v -> v.getId().equals(extraId)))
                .isTrue();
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
                .query("select pv from editlab_PromptVersion pv where pv.prompt.id = :promptId order by pv.number")
                .parameter("promptId", promptId)
                .list();
    }
}