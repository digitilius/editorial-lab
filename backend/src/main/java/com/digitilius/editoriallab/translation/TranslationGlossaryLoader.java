// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.OfficeSettings;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_TranslationGlossaryLoader")
public class TranslationGlossaryLoader {

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final ObjectMapper objectMapper;

    public TranslationGlossaryLoader(
            DataManager dataManager, SystemAuthenticator systemAuthenticator, ObjectMapper objectMapper) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.objectMapper = objectMapper;
    }

    public String glossaryJson(UUID officeId) {
        return systemAuthenticator.withSystem(() -> {
            OfficeSettings settings = dataManager.load(OfficeSettings.class)
                    .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                    .parameter("officeId", officeId)
                    .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                            .add("glossary", FetchPlan.BASE)
                            .add("dictionaries", FetchPlan.BASE))
                    .optional()
                    .orElse(null);

            LinkedHashSet<UUID> dictionaryIds = new LinkedHashSet<>();
            List<Dictionary> ordered = new ArrayList<>();

            if (settings != null && settings.getGlossary() != null) {
                addDictionary(ordered, dictionaryIds, settings.getGlossary());
            }
            if (settings != null && settings.getDictionaries() != null) {
                List<Dictionary> attached = new ArrayList<>(settings.getDictionaries());
                attached.sort(Comparator.comparing(Dictionary::getName, Comparator.nullsLast(String::compareToIgnoreCase))
                        .thenComparing(Dictionary::getId));
                for (Dictionary dictionary : attached) {
                    if (dictionary != null
                            && dictionary.getKind() == DictionaryKind.GLOSSARY) {
                        addDictionary(ordered, dictionaryIds, dictionary);
                    }
                }
            }

            List<Dictionary> officeOwned = dataManager.load(Dictionary.class)
                    .query("select d from editlab_Dictionary d where d.office.id = :officeId and d.kind = :kind")
                    .parameter("officeId", officeId)
                    .parameter("kind", DictionaryKind.GLOSSARY.getId())
                    .list();
            officeOwned.sort(Comparator.comparing(Dictionary::getName, Comparator.nullsLast(String::compareToIgnoreCase))
                    .thenComparing(Dictionary::getId));
            for (Dictionary dictionary : officeOwned) {
                addDictionary(ordered, dictionaryIds, dictionary);
            }

            List<Map<String, Object>> dictionariesPayload = new ArrayList<>();
            for (Dictionary dictionary : ordered) {
                dictionariesPayload.add(dictionaryPayload(dictionary));
            }
            try {
                return objectMapper.writeValueAsString(Map.of("dictionaries", dictionariesPayload));
            } catch (JacksonException e) {
                throw new IllegalStateException("Failed to serialize glossary", e);
            }
        });
    }

    private Map<String, Object> dictionaryPayload(Dictionary dictionary) {
        String approved = DictionaryEntryStatus.APPROVED.getId();
        String pending = DictionaryEntryStatus.PENDING_REVIEW.getId();
        List<DictionaryEntry> entries = dataManager.load(DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e where e.dictionary.id = :dictionaryId "
                        + "and (e.status is null or e.status = :approved or e.status = :pending) order by e.term")
                .parameter("dictionaryId", dictionary.getId())
                .parameter("approved", approved)
                .parameter("pending", pending)
                .list();

        List<Map<String, Object>> entryRows = new ArrayList<>();
        for (DictionaryEntry entry : entries) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("term", entry.getTerm());
            row.put("preferred", entry.getPreferred());
            row.put("variants", entry.getVariants());
            row.put("rule", entry.getRule());
            row.put("comment", entry.getComment());
            row.put("severity", entry.getSeverity() == null ? null : entry.getSeverity().getId());
            row.put(
                    "status",
                    entry.getStatus() == null
                            ? DictionaryEntryStatus.APPROVED.getId()
                            : entry.getStatus().getId());
            entryRows.add(row);
        }

        Map<String, Object> dict = new LinkedHashMap<>();
        dict.put("id", dictionary.getId().toString());
        dict.put("name", dictionary.getName());
        dict.put("entries", entryRows);
        return dict;
    }

    private static void addDictionary(List<Dictionary> ordered, LinkedHashSet<UUID> ids, Dictionary dictionary) {
        if (dictionary == null || dictionary.getId() == null || ids.contains(dictionary.getId())) {
            return;
        }
        ids.add(dictionary.getId());
        ordered.add(dictionary);
    }
}