// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeSettings;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class OfficeRulesLoaderTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    OfficeRulesLoader officeRulesLoader;

    private final List<EditorialOffice> offices = new ArrayList<>();
    private final List<Dictionary> dictionaries = new ArrayList<>();
    private final List<DictionaryEntry> entries = new ArrayList<>();
    private final List<OfficeSettings> settingsRows = new ArrayList<>();

    @Test
    void loadsAttachedSharedDictionaryAndFiltersEntryStatus() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Rules loader office");
        office.setSlug("rules-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        Dictionary shared = dataManager.create(Dictionary.class);
        shared.setName("Shared terms");
        shared.setKind(DictionaryKind.GLOSSARY);
        shared = dataManager.save(shared);
        dictionaries.add(shared);

        DictionaryEntry approved = dataManager.create(DictionaryEntry.class);
        approved.setDictionary(shared);
        approved.setOffice(null);
        approved.setTerm("alpha");
        approved.setStatus(DictionaryEntryStatus.APPROVED);
        approved = dataManager.save(approved);
        entries.add(approved);

        DictionaryEntry pending = dataManager.create(DictionaryEntry.class);
        pending.setDictionary(shared);
        pending.setOffice(null);
        pending.setTerm("beta");
        pending.setStatus(DictionaryEntryStatus.PENDING_REVIEW);
        pending = dataManager.save(pending);
        entries.add(pending);

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setDictionaries(new ArrayList<>(List.of(shared)));
        settings = dataManager.save(settings);
        settingsRows.add(settings);

        OfficeRules rules = officeRulesLoader.load(office.getId(), UUID.randomUUID());
        assertThat(rules.dictionaries()).hasSize(1);
        DictionarySnapshot snapshot = rules.dictionaries().getFirst();
        assertThat(snapshot.entries()).hasSize(1);
        assertThat(snapshot.entries().getFirst().term()).isEqualTo("alpha");
    }

    @Test
    void loadsLegacyGlossaryAndOfficeStopwordsWithoutDuplicate() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Stopwords office");
        office.setSlug("sw-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        Dictionary glossary = dataManager.create(Dictionary.class);
        glossary.setOffice(office);
        glossary.setName("Legacy glossary");
        glossary.setKind(DictionaryKind.GLOSSARY);
        glossary = dataManager.save(glossary);
        dictionaries.add(glossary);

        Dictionary stopwords = dataManager.create(Dictionary.class);
        stopwords.setOffice(office);
        stopwords.setName("Office SW");
        stopwords.setKind(DictionaryKind.STOPWORDS);
        stopwords = dataManager.save(stopwords);
        dictionaries.add(stopwords);

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setGlossary(glossary);
        settings.setDictionaries(new ArrayList<>(List.of(glossary, stopwords)));
        settings = dataManager.save(settings);
        settingsRows.add(settings);

        OfficeRules rules = officeRulesLoader.load(office.getId(), UUID.randomUUID());
        assertThat(rules.dictionaries()).extracting(DictionarySnapshot::name)
                .containsExactly("Legacy glossary", "Office SW");
    }

    @Test
    void loadsStopwordsWhenNoSettingsRow() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("No settings");
        office.setSlug("noset-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        Dictionary stopwords = dataManager.create(Dictionary.class);
        stopwords.setOffice(office);
        stopwords.setName("Lonely SW");
        stopwords.setKind(DictionaryKind.STOPWORDS);
        stopwords = dataManager.save(stopwords);
        dictionaries.add(stopwords);

        OfficeRules rules = officeRulesLoader.load(office.getId(), UUID.randomUUID());
        assertThat(rules.dictionaries()).extracting(DictionarySnapshot::name).containsExactly("Lonely SW");
    }

    @AfterEach
    void tearDown() {
        settingsRows.forEach(s -> dataManager.load(OfficeSettings.class).id(s.getId()).optional().ifPresent(row ->
                dataManager.save(new SaveContext().removing(row).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        settingsRows.clear();
        entries.forEach(e -> dataManager.load(DictionaryEntry.class).id(e.getId()).optional().ifPresent(row ->
                dataManager.save(new SaveContext().removing(row).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        entries.clear();
        dictionaries.forEach(d -> dataManager.load(Dictionary.class).id(d.getId()).optional().ifPresent(row ->
                dataManager.save(new SaveContext().removing(row).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        dictionaries.clear();
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        offices.forEach(office -> dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(o ->
                dataManager.save(new SaveContext().removing(o).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        offices.clear();
    }
}