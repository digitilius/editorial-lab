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
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component("editlab_TranslationGlossaryLoader")
public class TranslationGlossaryLoader {

    static final int GLOSSARY_JSON_CHAR_BUDGET = 16_000;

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
        return glossaryJson(officeId, null);
    }

    public String glossaryJson(UUID officeId, @Nullable String referenceText) {
        return systemAuthenticator.withSystem(() -> {
            List<Dictionary> ordered = loadOrderedGlossaries(officeId);
            List<Map<String, Object>> dictionariesPayload = new ArrayList<>();
            for (Dictionary dictionary : ordered) {
                dictionariesPayload.add(dictionaryPayload(dictionary));
            }
            String trimmedReference = referenceText == null ? "" : referenceText.strip();
            if (!trimmedReference.isEmpty()) {
                dictionariesPayload = applyBudget(dictionariesPayload, trimmedReference);
            }
            try {
                return objectMapper.writeValueAsString(Map.of("dictionaries", dictionariesPayload));
            } catch (JacksonException e) {
                throw new IllegalStateException("Failed to serialize glossary", e);
            }
        });
    }

    private List<Dictionary> loadOrderedGlossaries(UUID officeId) {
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
                if (dictionary != null && dictionary.getKind() == DictionaryKind.GLOSSARY) {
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
        return ordered;
    }

    List<Map<String, Object>> applyBudget(List<Map<String, Object>> dictionaries, String referenceText) {
        String haystack = referenceText.toLowerCase(Locale.ROOT);
        try {
            String fullJson = objectMapper.writeValueAsString(Map.of("dictionaries", dictionaries));
            if (fullJson.length() <= GLOSSARY_JSON_CHAR_BUDGET) {
                return dictionaries;
            }
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize glossary", e);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> dictionary : dictionaries) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> entries = (List<Map<String, Object>>) dictionary.get("entries");
            if (entries == null || entries.isEmpty()) {
                continue;
            }
            List<Map<String, Object>> matched = new ArrayList<>();
            List<Map<String, Object>> unmatched = new ArrayList<>();
            for (Map<String, Object> entry : entries) {
                if (entryMatchesReference(entry, haystack)) {
                    matched.add(entry);
                } else {
                    unmatched.add(entry);
                }
            }
            List<Map<String, Object>> orderedEntries = new ArrayList<>(matched.size() + unmatched.size());
            orderedEntries.addAll(matched);
            orderedEntries.addAll(unmatched);

            Map<String, Object> dictCopy = new LinkedHashMap<>(dictionary);
            dictCopy.put("entries", new ArrayList<Map<String, Object>>());
            result.add(dictCopy);

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> kept = (List<Map<String, Object>>) dictCopy.get("entries");
            for (Map<String, Object> entry : orderedEntries) {
                kept.add(entry);
                try {
                    String json = objectMapper.writeValueAsString(Map.of("dictionaries", result));
                    if (json.length() > GLOSSARY_JSON_CHAR_BUDGET) {
                        kept.removeLast();
                        break;
                    }
                } catch (JacksonException e) {
                    throw new IllegalStateException("Failed to serialize glossary", e);
                }
            }
            if (kept.isEmpty()) {
                result.removeLast();
            }
        }
        return result;
    }

    static boolean entryMatchesReference(Map<String, Object> entry, String haystackLower) {
        if (matchesHaystack(entry.get("term"), haystackLower)) {
            return true;
        }
        if (matchesHaystack(entry.get("preferred"), haystackLower)) {
            return true;
        }
        Object variants = entry.get("variants");
        if (variants instanceof String variantsText && !variantsText.isBlank()) {
            for (String token : variantsText.split("[,;\\n\\r]+")) {
                String trimmed = token.strip();
                if (trimmed.length() >= 2 && haystackLower.contains(trimmed.toLowerCase(Locale.ROOT))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesHaystack(@Nullable Object value, String haystackLower) {
        if (!(value instanceof String text) || text.isBlank()) {
            return false;
        }
        return haystackLower.contains(text.toLowerCase(Locale.ROOT));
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
            entryRows.add(compactEntry(entry));
        }

        Map<String, Object> dict = new LinkedHashMap<>();
        dict.put("id", dictionary.getId().toString());
        dict.put("name", dictionary.getName());
        dict.put("entries", entryRows);
        return dict;
    }

    static Map<String, Object> compactEntry(DictionaryEntry entry) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("term", entry.getTerm());
        row.put("preferred", entry.getPreferred());
        row.put(
                "status",
                entry.getStatus() == null
                        ? DictionaryEntryStatus.APPROVED.getId()
                        : entry.getStatus().getId());
        putIfPresent(row, "variants", entry.getVariants());
        putIfPresent(row, "rule", entry.getRule());
        putIfPresent(row, "comment", entry.getComment());
        if (entry.getSeverity() != null) {
            row.put("severity", entry.getSeverity().getId());
        }
        return row;
    }

    private static void putIfPresent(Map<String, Object> row, String key, @Nullable String value) {
        if (value != null && !value.isBlank()) {
            row.put(key, value);
        }
    }

    private static void addDictionary(List<Dictionary> ordered, LinkedHashSet<UUID> ids, Dictionary dictionary) {
        if (dictionary == null || dictionary.getId() == null || ids.contains(dictionary.getId())) {
            return;
        }
        ids.add(dictionary.getId());
        ordered.add(dictionary);
    }
}