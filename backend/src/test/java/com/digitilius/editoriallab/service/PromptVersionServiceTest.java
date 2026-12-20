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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class PromptVersionServiceTest {

    @Autowired
    PromptVersionService promptVersionService;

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
    void createDraftIncrementsNumberAndCopiesLatest() {
        Prompt prompt = createPrompt("workflow.test");
        User admin = adminUser();
        PromptVersion first = saveDraft(prompt, 1, "v1 body", admin);
        first.setStatus(PromptStatus.APPROVED);
        dataManager.save(first);

        PromptVersion draft = promptVersionService.createDraft(prompt.getId(), null);

        assertThat(draft.getNumber()).isEqualTo(2);
        assertThat(draft.getStatus()).isEqualTo(PromptStatus.DRAFT);
        assertThat(draft.getText()).isEqualTo("v1 body");
        assertThat(draft.getAuthor().getId()).isEqualTo(admin.getId());
    }

    @Test
    void updateDraftRejectsNonDraft() {
        Prompt prompt = createPrompt("workflow.update");
        PromptVersion approved = saveDraft(prompt, 1, "text", adminUser());
        approved.setStatus(PromptStatus.APPROVED);
        dataManager.save(approved);

        assertThatThrownBy(() -> promptVersionService.updateDraft(approved.getId(), "x", null, null))
                .isInstanceOf(PromptVersionException.class)
                .extracting(e -> ((PromptVersionException) e).getCode())
                .isEqualTo(PromptVersionException.Code.ILLEGAL_TRANSITION);
    }

    @Test
    void sendToReviewRequiresTextAndValidParams() {
        Prompt prompt = createPrompt("workflow.review");
        PromptVersion draft = promptVersionService.createDraft(prompt.getId(), null);

        assertThatThrownBy(() -> promptVersionService.sendToReview(draft.getId()))
                .isInstanceOf(PromptVersionException.class)
                .extracting(e -> ((PromptVersionException) e).getCode())
                .isEqualTo(PromptVersionException.Code.BLANK_TEXT);

        assertThatThrownBy(() -> promptVersionService.updateDraft(draft.getId(), "ok", null, "{not-json"))
                .isInstanceOf(PromptVersionException.class)
                .extracting(e -> ((PromptVersionException) e).getCode())
                .isEqualTo(PromptVersionException.Code.INVALID_PARAMS);

        PromptVersion withBadParams = dataManager.load(PromptVersion.class).id(draft.getId()).one();
        withBadParams.setText("ok");
        withBadParams.setParams("{not-json");
        dataManager.save(withBadParams);
        assertThatThrownBy(() -> promptVersionService.sendToReview(draft.getId()))
                .isInstanceOf(PromptVersionException.class)
                .extracting(e -> ((PromptVersionException) e).getCode())
                .isEqualTo(PromptVersionException.Code.INVALID_PARAMS);

        PromptVersion onReview = promptVersionService.updateDraft(draft.getId(), "ok", "gpt-test", "{\"k\":1}");
        onReview = promptVersionService.sendToReview(onReview.getId());
        assertThat(onReview.getStatus()).isEqualTo(PromptStatus.ON_REVIEW);
    }

    @Test
    void approveRetiresPreviousApprovedAndWarnsSameReviewer() {
        Prompt prompt = createPrompt("workflow.approve");
        User admin = adminUser();

        PromptVersion v1 = saveDraft(prompt, 1, "first", admin);
        v1.setStatus(PromptStatus.APPROVED);
        dataManager.save(v1);

        PromptVersion draft = promptVersionService.createDraft(prompt.getId(), null);
        promptVersionService.updateDraft(draft.getId(), "second", null, null);
        promptVersionService.sendToReview(draft.getId());

        PromptVersionApproveResult result = promptVersionService.approve(draft.getId());

        assertThat(result.version().getStatus()).isEqualTo(PromptStatus.APPROVED);
        assertThat(result.reviewerEqualsAuthor()).isTrue();

        PromptVersion reloadedV1 = dataManager.load(PromptVersion.class).id(v1.getId()).one();
        assertThat(reloadedV1.getStatus()).isEqualTo(PromptStatus.RETIRED);
        assertThat(reloadedV1.getRetiredAt()).isNotNull();
    }

    @Test
    void rejectRequiresComment() {
        Prompt prompt = createPrompt("workflow.reject");
        PromptVersion draft = promptVersionService.createDraft(prompt.getId(), null);
        promptVersionService.updateDraft(draft.getId(), "body", null, null);
        promptVersionService.sendToReview(draft.getId());

        assertThatThrownBy(() -> promptVersionService.reject(draft.getId(), "  "))
                .isInstanceOf(PromptVersionException.class)
                .extracting(e -> ((PromptVersionException) e).getCode())
                .isEqualTo(PromptVersionException.Code.MISSING_REVIEW_COMMENT);

        PromptVersion retired = promptVersionService.reject(draft.getId(), "needs work");
        assertThat(retired.getStatus()).isEqualTo(PromptStatus.RETIRED);
        assertThat(retired.getReviewComment()).isEqualTo("needs work");
    }

    @Test
    void retireOnlyFromApproved() {
        Prompt prompt = createPrompt("workflow.retire");
        PromptVersion draft = promptVersionService.createDraft(prompt.getId(), null);

        assertThatThrownBy(() -> promptVersionService.retire(draft.getId()))
                .isInstanceOf(PromptVersionException.class)
                .extracting(e -> ((PromptVersionException) e).getCode())
                .isEqualTo(PromptVersionException.Code.ILLEGAL_TRANSITION);

        promptVersionService.updateDraft(draft.getId(), "body", null, null);
        promptVersionService.sendToReview(draft.getId());
        promptVersionService.approve(draft.getId());
        PromptVersion retired = promptVersionService.retire(draft.getId());
        assertThat(retired.getStatus()).isEqualTo(PromptStatus.RETIRED);
    }

    private Prompt createPrompt(String code) {
        Prompt prompt = dataManager.create(Prompt.class);
        prompt.setCode(code + "-" + System.nanoTime());
        prompt.setPurpose(PromptPurpose.CHECK);
        prompt = dataManager.save(prompt);
        prompts.add(prompt);
        return prompt;
    }

    private PromptVersion saveDraft(Prompt prompt, int number, String text, User author) {
        PromptVersion version = dataManager.create(PromptVersion.class);
        version.setPrompt(prompt);
        version.setNumber(number);
        version.setText(text);
        version.setStatus(PromptStatus.DRAFT);
        version.setAuthor(author);
        return dataManager.save(version);
    }

    private User adminUser() {
        return (User) userRepository.loadUserByUsername("admin");
    }
}