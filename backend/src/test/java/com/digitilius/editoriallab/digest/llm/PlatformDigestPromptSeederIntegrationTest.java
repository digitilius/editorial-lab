// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest.llm;

import com.digitilius.editoriallab.entity.Prompt;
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
    "main.datasource.url=jdbc:hsqldb:mem:platform_digest_prompt_seeder_it;DB_CLOSE_DELAY=-1"
})
class PlatformDigestPromptSeederIntegrationTest {

    @Autowired
    PlatformDigestPromptSeeder seeder;

    @Autowired
    DataManager dataManager;

    @Autowired
    PromptRegistry promptRegistry;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void startupSeedsDigestEnrichPrompt() {
        List<Prompt> prompts = dataManager.load(Prompt.class)
                .query("select p from editlab_Prompt p where p.code = :code and p.office is null")
                .parameter("code", "digest.item_enrich")
                .list();
        assertThat(prompts).hasSize(1);
        List<PromptVersion> versions = dataManager.load(PromptVersion.class)
                .query("select pv from editlab_PromptVersion pv where pv.prompt.id = :promptId")
                .parameter("promptId", prompts.getFirst().getId())
                .list();
        assertThat(versions).hasSize(1);
    }

    @Test
    void ensureAllIsIdempotent() throws PromptNotApprovedException {
        seeder.ensureAll();
        long count = dataManager.loadValue(
                        "select count(pv) from editlab_PromptVersion pv "
                                + "where pv.prompt.code = 'digest.item_enrich' and pv.prompt.office is null",
                        Long.class)
                .one();
        assertThat(count).isEqualTo(1);
        assertThat(promptRegistry.approved("digest.item_enrich", UUID.randomUUID()).getText())
                .contains("{{items}}");
    }
}