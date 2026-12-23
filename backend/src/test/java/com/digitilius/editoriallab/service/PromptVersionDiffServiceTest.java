// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.process.BpmnLineDiff;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.security.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class PromptVersionDiffServiceTest {

    @Autowired
    PromptVersionDiffService promptVersionDiffService;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    final List<Prompt> prompts = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (Prompt prompt : prompts) {
            jdbcTemplate.update("delete from EDITLAB_PROMPT_VERSION where PROMPT_ID = ?", prompt.getId());
            jdbcTemplate.update("delete from EDITLAB_PROMPT where ID = ?", prompt.getId());
        }
        prompts.clear();
    }

    @Test
    void diffOrdersByNumber() {
        Prompt prompt = createPrompt();
        User admin = adminUser();
        PromptVersion v1 = saveVersion(prompt, 1, "alpha", "m1", null, admin);
        PromptVersion v2 = saveVersion(prompt, 2, "beta", "m1", null, admin);

        String forward = promptVersionDiffService.diff(v1.getId(), v2.getId());
        String reversed = promptVersionDiffService.diff(v2.getId(), v1.getId());

        assertThat(forward).isEqualTo(reversed);
        assertThat(forward).contains("-alpha");
        assertThat(forward).contains("+beta");
    }

    @Test
    void identicalTextReturnsNoDifferences() {
        Prompt prompt = createPrompt();
        User admin = adminUser();
        PromptVersion v1 = saveVersion(prompt, 1, "same\nbody", "m", null, admin);
        PromptVersion v2 = saveVersion(prompt, 2, "same\nbody", "m", null, admin);

        String diff = promptVersionDiffService.diff(v1.getId(), v2.getId());

        assertThat(diff).isEqualTo(BpmnLineDiff.NO_DIFFERENCES);
    }

    @Test
    void changedLinesMarked() {
        Prompt prompt = createPrompt();
        User admin = adminUser();
        PromptVersion v1 = saveVersion(prompt, 1, "line1\nline2", null, null, admin);
        PromptVersion v2 = saveVersion(prompt, 2, "line1\nline3", null, null, admin);

        String diff = promptVersionDiffService.diff(v1.getId(), v2.getId());

        assertThat(diff).contains("-line2");
        assertThat(diff).contains("+line3");
    }

    @Test
    void differentModelAddsMetadata() {
        Prompt prompt = createPrompt();
        User admin = adminUser();
        PromptVersion v1 = saveVersion(prompt, 1, "same text", "old-model", null, admin);
        PromptVersion v2 = saveVersion(prompt, 2, "same text", "new-model", null, admin);

        String diff = promptVersionDiffService.diff(v1.getId(), v2.getId());

        assertThat(diff).startsWith("--- метаданные ---");
        assertThat(diff).contains("-модель: old-model");
        assertThat(diff).contains("+модель: new-model");
        assertThat(diff).contains(BpmnLineDiff.NO_DIFFERENCES);
    }

    private Prompt createPrompt() {
        Prompt prompt = dataManager.create(Prompt.class);
        prompt.setCode("diff-test-" + System.nanoTime());
        prompt.setPurpose(PromptPurpose.CHECK);
        prompt = dataManager.save(prompt);
        prompts.add(prompt);
        return prompt;
    }

    private PromptVersion saveVersion(
            Prompt prompt,
            int number,
            String text,
            String model,
            String params,
            User author
    ) {
        PromptVersion version = dataManager.create(PromptVersion.class);
        version.setPrompt(prompt);
        version.setNumber(number);
        version.setText(text);
        version.setModel(model);
        version.setParams(params);
        version.setStatus(PromptStatus.DRAFT);
        version.setAuthor(author);
        return dataManager.save(version);
    }

    private User adminUser() {
        return (User) userRepository.loadUserByUsername("admin");
    }
}
