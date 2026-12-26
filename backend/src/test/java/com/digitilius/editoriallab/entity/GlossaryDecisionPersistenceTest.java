// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.core.security.UserRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class GlossaryDecisionPersistenceTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Dictionary dictionary;
    DictionaryEntry entry;
    Membership editor;

    @AfterEach
    void cleanup() {
        if (office != null) {
            UUID officeId = office.getId();
            removeAll(GlossaryDecision.class, "editlab_GlossaryDecision", officeId);
            removeAll(DictionaryEntry.class, "editlab_DictionaryEntry", officeId);
            removeAll(Dictionary.class, "editlab_Dictionary", officeId);
            removeAll(Membership.class, "editlab_Membership", officeId);
            removeEntity(office);
            office = null;
        }
    }

    @Test
    void saveAndLoad() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Glossary decision office");
        office.setSlug("glossary-decision-" + System.nanoTime());
        office = dataManager.save(office);

        editor = dataManager.create(Membership.class);
        editor.setUser(admin);
        editor.setOffice(office);
        editor.setRole(MembershipRole.EDITOR);
        editor.setActive(true);
        editor = dataManager.save(editor);

        dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary.setName("Glossary");
        dictionary = dataManager.save(dictionary);

        entry = dataManager.create(DictionaryEntry.class);
        entry.setDictionary(dictionary);
        entry.setOffice(office);
        entry.setTerm("term");
        entry.setStatus(DictionaryEntryStatus.PENDING_REVIEW);
        entry = dataManager.save(entry);

        GlossaryDecision decision = dataManager.create(GlossaryDecision.class);
        decision.setOffice(office);
        decision.setEntry(entry);
        decision.setDecision("approve");
        decision.setDecidedBy(editor);
        decision.setDecidedAt(OffsetDateTime.now());
        GlossaryDecision saved = dataManager.save(decision);

        GlossaryDecision loaded = dataManager.load(GlossaryDecision.class).id(saved.getId()).one();
        assertThat(loaded.getEntry().getId()).isEqualTo(entry.getId());
        assertThat(loaded.getOffice().getId()).isEqualTo(office.getId());
        assertThat(loaded.getDecidedBy().getId()).isEqualTo(editor.getId());
    }

    private void removeEntity(Object entity) {
        dataManager.save(new SaveContext()
                .removing(entity)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    private <T> void removeAll(Class<T> type, String entityName, UUID officeId) {
        dataManager.load(type)
                .query("select e from " + entityName + " e where e.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(this::removeEntity);
    }
}