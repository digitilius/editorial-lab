// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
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
class Step330DictionaryEntityTest {

    @Autowired
    DataManager dataManager;

    private final List<EditorialOffice> offices = new ArrayList<>();
    private final List<Dictionary> dictionaries = new ArrayList<>();
    private final List<DictionaryEntry> entries = new ArrayList<>();
    private final List<OfficeSettings> settingsRows = new ArrayList<>();

    @Test
    void persistsSharedDictionaryAndEntryWithNullOffice() {
        Dictionary shared = dataManager.create(Dictionary.class);
        shared.setName("Platform glossary");
        shared.setKind(DictionaryKind.GLOSSARY);
        shared = dataManager.save(shared);
        dictionaries.add(shared);

        DictionaryEntry entry = dataManager.create(DictionaryEntry.class);
        entry.setDictionary(shared);
        entry.setOffice(null);
        entry.setTerm("workflow");
        entry.setPreferred("процесс");
        entry = dataManager.save(entry);
        entries.add(entry);

        Dictionary reloaded = dataManager.load(Dictionary.class).id(shared.getId()).one();
        assertThat(reloaded.getOffice()).isNull();

        DictionaryEntry reloadedEntry = dataManager.load(DictionaryEntry.class).id(entry.getId()).one();
        assertThat(reloadedEntry.getOffice()).isNull();
        assertThat(reloadedEntry.getStatus()).isEqualTo(DictionaryEntryStatus.APPROVED);
    }

    @Test
    void officeSettingsManyToManyDictionaries() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Dict attach office");
        office.setSlug("dict-attach-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        Dictionary glossary = dataManager.create(Dictionary.class);
        glossary.setName("Attached glossary");
        glossary.setKind(DictionaryKind.GLOSSARY);
        glossary = dataManager.save(glossary);
        dictionaries.add(glossary);

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setDictionaries(new ArrayList<>(List.of(glossary)));
        settings = dataManager.save(settings);
        settingsRows.add(settings);

        OfficeSettings loaded = dataManager.load(OfficeSettings.class)
                .id(settings.getId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("dictionaries", FetchPlan.BASE))
                .one();
        assertThat(loaded.getDictionaries()).hasSize(1);
        assertThat(loaded.getDictionaries().getFirst().getName()).isEqualTo("Attached glossary");
    }

    @Test
    void deletingOfficeRemovesOfficeOwnedDictionaryButKeepsShared() {
        Dictionary shared = dataManager.create(Dictionary.class);
        shared.setName("Shared survive");
        shared.setKind(DictionaryKind.STOPWORDS);
        shared = dataManager.save(shared);
        dictionaries.add(shared);

        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Delete dict office");
        office.setSlug("dict-del-" + System.nanoTime());
        office = dataManager.save(office);
        UUID officeId = office.getId();

        Dictionary scoped = dataManager.create(Dictionary.class);
        scoped.setOffice(office);
        scoped.setName("Office stopwords");
        scoped.setKind(DictionaryKind.STOPWORDS);
        scoped = dataManager.save(scoped);

        TestEventCleanup.prepareOfficeTeardown(dataManager, List.of(office));
        dataManager.save(new SaveContext().removing(office).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));

        assertThat(dataManager.load(Dictionary.class).id(shared.getId()).optional()).isPresent();
        assertThat(dataManager.load(Dictionary.class)
                .query("select d from editlab_Dictionary d where d.office.id = :officeId")
                .parameter("officeId", officeId)
                .list()).isEmpty();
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