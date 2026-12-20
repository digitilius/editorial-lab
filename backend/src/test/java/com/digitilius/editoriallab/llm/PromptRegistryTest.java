// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptPurpose;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.service.PromptVersionService;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class PromptRegistryTest {

    @Autowired
    PromptRegistry promptRegistry;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    PromptVersionService promptVersionService;

    EditorialOffice office;
    Prompt officePrompt;
    Prompt platformPrompt;
    PromptVersion officeApproved;
    PromptVersion platformApproved;

    @AfterEach
    void tearDown() {
        TestEventCleanup.deleteForOffices(dataManager, office != null ? List.of(office) : List.of());
        for (Prompt prompt : new Prompt[] {officePrompt, platformPrompt}) {
            if (prompt != null) {
                jdbcTemplate.update("delete from EDITLAB_PROMPT_VERSION where PROMPT_ID = ?", prompt.getId());
                jdbcTemplate.update("delete from EDITLAB_PROMPT where ID = ?", prompt.getId());
            }
        }
        remove(office);
    }

    @Test
    void officePromptOverridesPlatformForSameCode() throws PromptNotApprovedException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();

        platformPrompt = createPrompt("check.shared", null, PromptPurpose.CHECK);
        platformApproved = approvedVersion(platformPrompt, 1, "platform text", admin);

        officePrompt = createPrompt("check.shared", office, PromptPurpose.CHECK);
        officeApproved = approvedVersion(officePrompt, 1, "office text", admin);

        PromptVersion loaded = promptRegistry.approved("check.shared", office.getId());
        assertThat(loaded.getId()).isEqualTo(officeApproved.getId());
        assertThat(loaded.getText()).isEqualTo("office text");
    }

    @Test
    void returnsOnlyApprovedVersion() throws PromptNotApprovedException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        officePrompt = createPrompt("writer.draft", office, PromptPurpose.WRITER);
        officeApproved = approvedVersion(officePrompt, 1, "approved", admin);

        PromptVersion draft = dataManager.create(PromptVersion.class);
        draft.setPrompt(officePrompt);
        draft.setNumber(2);
        draft.setText("draft");
        draft.setStatus(PromptStatus.DRAFT);
        draft.setAuthor(admin);
        dataManager.save(draft);

        PromptVersion loaded = promptRegistry.approved("writer.draft", office.getId());
        assertThat(loaded.getId()).isEqualTo(officeApproved.getId());
    }

    @Test
    void missingPromptThrows() {
        office = saveOffice();
        assertThatThrownBy(() -> promptRegistry.approved("missing.code", office.getId()))
                .isInstanceOf(PromptNotApprovedException.class);
    }

    @Test
    void registryReturnsLatestApprovedAfterWorkflow() throws PromptNotApprovedException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        officePrompt = createPrompt("check.workflow_registry", office, PromptPurpose.CHECK);

        PromptVersion v1 = dataManager.create(PromptVersion.class);
        v1.setPrompt(officePrompt);
        v1.setNumber(1);
        v1.setText("version one");
        v1.setStatus(PromptStatus.APPROVED);
        v1.setAuthor(admin);
        dataManager.save(v1);

        PromptVersion draft = promptVersionService.createDraft(officePrompt.getId(), null);
        promptVersionService.updateDraft(draft.getId(), "version two", null, null);
        promptVersionService.sendToReview(draft.getId());
        promptVersionService.approve(draft.getId());

        PromptVersion loaded = promptRegistry.approved("check.workflow_registry", office.getId());
        assertThat(loaded.getId()).isEqualTo(draft.getId());
        assertThat(loaded.getText()).isEqualTo("version two");

        PromptVersion reloadedV1 = dataManager.load(PromptVersion.class).id(v1.getId()).one();
        assertThat(reloadedV1.getStatus()).isEqualTo(PromptStatus.RETIRED);
    }

    @Test
    void retireOnlyApprovedPromptThrowsFromRegistry() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        officePrompt = createPrompt("check.retire_only", office, PromptPurpose.CHECK);

        PromptVersion approved = approvedVersion(officePrompt, 1, "only", admin);
        promptVersionService.retire(approved.getId());

        assertThatThrownBy(() -> promptRegistry.approved("check.retire_only", office.getId()))
                .isInstanceOf(PromptNotApprovedException.class);
    }

    @Test
    void draftOnlyThrows() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = saveOffice();
        officePrompt = createPrompt("check.only_draft", office, PromptPurpose.CHECK);
        PromptVersion draft = dataManager.create(PromptVersion.class);
        draft.setPrompt(officePrompt);
        draft.setNumber(1);
        draft.setText("draft only");
        draft.setStatus(PromptStatus.DRAFT);
        draft.setAuthor(admin);
        dataManager.save(draft);

        assertThatThrownBy(() -> promptRegistry.approved("check.only_draft", office.getId()))
                .isInstanceOf(PromptNotApprovedException.class);
    }

    private EditorialOffice saveOffice() {
        EditorialOffice created = dataManager.create(EditorialOffice.class);
        created.setName("Prompt registry office");
        created.setSlug("prompt-registry-" + System.nanoTime());
        return dataManager.save(created);
    }

    private Prompt createPrompt(String code, EditorialOffice promptOffice, PromptPurpose purpose) {
        Prompt prompt = dataManager.create(Prompt.class);
        prompt.setCode(code);
        prompt.setPurpose(purpose);
        prompt.setOffice(promptOffice);
        return dataManager.save(prompt);
    }

    private PromptVersion approvedVersion(Prompt prompt, int number, String text, User admin) {
        PromptVersion version = dataManager.create(PromptVersion.class);
        version.setPrompt(prompt);
        version.setNumber(number);
        version.setText(text);
        version.setStatus(PromptStatus.APPROVED);
        version.setAuthor(admin);
        return dataManager.save(version);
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