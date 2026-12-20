// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.security.UserRepository;
import io.jmix.core.validation.CustomValidationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class PromptVersionImmutabilityTest {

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

    @ParameterizedTest
    @EnumSource(value = PromptStatus.class, names = {"ON_REVIEW", "APPROVED", "RETIRED"})
    void cannotChangeContentWhenNotDraft(PromptStatus status) {
        Prompt prompt = createPrompt();
        User admin = (User) userRepository.loadUserByUsername("admin");
        PromptVersion version = dataManager.create(PromptVersion.class);
        version.setPrompt(prompt);
        version.setNumber(1);
        version.setText("original");
        version.setModel("model-a");
        version.setParams("{\"a\":1}");
        version.setStatus(status);
        version.setAuthor(admin);
        version = dataManager.save(version);

        PromptVersion loaded = dataManager.load(PromptVersion.class).id(version.getId()).one();
        loaded.setText("changed");

        assertThatThrownBy(() -> dataManager.save(loaded))
                .isInstanceOf(CustomValidationException.class);
    }

    @Test
    void draftContentCanBeUpdated() {
        Prompt prompt = createPrompt();
        User admin = (User) userRepository.loadUserByUsername("admin");
        PromptVersion version = dataManager.create(PromptVersion.class);
        version.setPrompt(prompt);
        version.setNumber(1);
        version.setText("draft");
        version.setStatus(PromptStatus.DRAFT);
        version.setAuthor(admin);
        version = dataManager.save(version);

        PromptVersion loaded = dataManager.load(PromptVersion.class).id(version.getId()).one();
        loaded.setText("updated draft");
        dataManager.save(loaded);
    }

    private Prompt createPrompt() {
        Prompt prompt = dataManager.create(Prompt.class);
        prompt.setCode("immutable-" + System.nanoTime());
        prompt.setPurpose(PromptPurpose.WRITER);
        prompt = dataManager.save(prompt);
        prompts.add(prompt);
        return prompt;
    }
}