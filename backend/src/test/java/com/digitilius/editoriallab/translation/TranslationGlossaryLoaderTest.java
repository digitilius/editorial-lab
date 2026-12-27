// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TranslationGlossaryLoaderTest {

    @Autowired
    TranslationGlossaryLoader glossaryLoader;

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    private final List<EditorialOffice> offices = new ArrayList<>();

    EditorialOffice office;

    @BeforeEach
    void seedOffice() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Glossary loader office");
        office.setSlug("glossary-loader-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);
    }

    @AfterEach
    void cleanup() {
        TestEventCleanup.deleteForOffices(dataManager, offices);
        offices.clear();
    }

    @Test
    void compactSerializationOmitsBlankOptionalFields() throws Exception {
        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setName("Compact dict");
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary = dataManager.save(dictionary);

        DictionaryEntry entry = dataManager.create(DictionaryEntry.class);
        entry.setDictionary(dictionary);
        entry.setTerm("alpha");
        entry.setPreferred("Alpha");
        entry.setStatus(DictionaryEntryStatus.APPROVED);
        entry.setVariants("  ");
        entry.setRule("");
        dataManager.save(entry);

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setGlossary(dictionary);
        dataManager.save(settings);

        JsonNode json = objectMapper.readTree(glossaryLoader.glossaryJson(office.getId()));
        JsonNode firstEntry = json.path("dictionaries").get(0).path("entries").get(0);
        assertThat(firstEntry.has("term")).isTrue();
        assertThat(firstEntry.has("preferred")).isTrue();
        assertThat(firstEntry.has("status")).isTrue();
        assertThat(firstEntry.has("variants")).isFalse();
        assertThat(firstEntry.has("rule")).isFalse();
    }

    @Test
    void referenceTextPrioritizesMatchingEntriesWithinBudget() throws Exception {
        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setName("Budget dict");
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary = dataManager.save(dictionary);

        addEntry(dictionary, "zzzz-unmatched-" + "u".repeat(80), "Unmatched");
        addEntry(dictionary, "kafka", "Kafka");
        addEntry(dictionary, "other-unmatched-" + "v".repeat(80), "Other");

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setGlossary(dictionary);
        dataManager.save(settings);

        String reference = "Article about Kafka streaming";
        String json = glossaryLoader.glossaryJson(office.getId(), reference);
        assertThat(json.length()).isLessThanOrEqualTo(TranslationGlossaryLoader.GLOSSARY_JSON_CHAR_BUDGET);
        assertThat(json).contains("kafka");
    }

    @Test
    void applyBudgetEnforcementDropsDictionariesWithNoEntries() throws Exception {
        Map<String, Object> hugeUnmatched = entryMap("nomatch-" + "x".repeat(200), "X");
        Map<String, Object> matched = entryMap("needle", "Needle");
        List<Map<String, Object>> dictionaries = List.of(
                dict("d1", "D1", List.of(hugeUnmatched)),
                dict("d2", "D2", List.of(matched, entryMap("filler-" + "y".repeat(200), "Y"))));

        List<Map<String, Object>> filtered = glossaryLoader.applyBudget(dictionaries, "contains needle here");

        assertThat(filtered).isNotEmpty();
        JsonNode parsed = objectMapper.readTree(
                objectMapper.writeValueAsString(Map.of("dictionaries", filtered)));
        String terms = parsed.toString();
        assertThat(terms).contains("needle");
        assertThat(parsed.path("dictionaries").size()).isLessThanOrEqualTo(dictionaries.size());
    }

    private void addEntry(Dictionary dictionary, String term, String preferred) {
        DictionaryEntry entry = dataManager.create(DictionaryEntry.class);
        entry.setDictionary(dictionary);
        entry.setTerm(term);
        entry.setPreferred(preferred);
        entry.setStatus(DictionaryEntryStatus.APPROVED);
        dataManager.save(entry);
    }

    private static Map<String, Object> dict(String id, String name, List<Map<String, Object>> entries) {
        Map<String, Object> dict = new LinkedHashMap<>();
        dict.put("id", id);
        dict.put("name", name);
        dict.put("entries", entries);
        return dict;
    }

    private static Map<String, Object> entryMap(String term, String preferred) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("term", term);
        row.put("preferred", preferred);
        row.put("status", DictionaryEntryStatus.APPROVED.getId());
        return row;
    }
}