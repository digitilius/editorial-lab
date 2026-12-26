// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.process.GlossaryTermApprovalCoordinator;
import com.digitilius.editoriallab.service.dictionary.DictionaryEntryOfficeSync;
import com.digitilius.editoriallab.service.dictionary.DictionaryTermNormalization;
import com.digitilius.editoriallab.view.dictionary.DictionarySpreadsheetIo;
import com.digitilius.editoriallab.view.dictionary.DictionarySpreadsheetIo.ParsedRow;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_DictionaryEntryImportService")
public class DictionaryEntryImportService {

    private final DataManager dataManager;
    private final GlossaryTermApprovalCoordinator glossaryTermApprovalCoordinator;

    public DictionaryEntryImportService(DataManager dataManager,
                                        GlossaryTermApprovalCoordinator glossaryTermApprovalCoordinator) {
        this.dataManager = dataManager;
        this.glossaryTermApprovalCoordinator = glossaryTermApprovalCoordinator;
    }

    public record ImportResult(int inserted, int updated, int skipped) {}

    /**
     * Upserts entries by normalized term (trim, collapsed whitespace, case-insensitive). Duplicate rows in the
     * same file update the same entry; the last row wins and counts as updated.
     */
    @Transactional
    public ImportResult importRows(Dictionary dictionary, InputStream inputStream, String fileName) throws IOException {
        List<ParsedRow> rows = DictionarySpreadsheetIo.parseImport(inputStream, fileName);
        Map<String, ParsedRow> deduped = new LinkedHashMap<>();
        int skipped = 0;
        for (ParsedRow row : rows) {
            String key = DictionaryTermNormalization.normalizeKey(row.term());
            if (key.isEmpty()) {
                skipped++;
                continue;
            }
            deduped.put(key, row);
        }

        Map<String, DictionaryEntry> existing = loadExistingByKey(dictionary);
        SaveContext saveContext = new SaveContext();
        List<DictionaryEntry> savedEntries = new java.util.ArrayList<>();
        int inserted = 0;
        int updated = 0;
        for (Map.Entry<String, ParsedRow> entry : deduped.entrySet()) {
            ParsedRow row = entry.getValue();
            String displayTerm = DictionaryTermNormalization.normalizeDisplayTerm(row.term());
            if (displayTerm == null) {
                skipped++;
                continue;
            }
            DictionaryEntry entity = existing.get(entry.getKey());
            if (entity == null) {
                entity = dataManager.create(DictionaryEntry.class);
                DictionaryEntryOfficeSync.syncOffice(entity, dictionary);
                entity.setTerm(displayTerm);
                inserted++;
            } else {
                entity.setTerm(displayTerm);
                DictionaryEntryOfficeSync.syncOffice(entity, dictionary);
                updated++;
            }
            applyRow(entity, row);
            saveContext.saving(entity);
            savedEntries.add(entity);
        }
        dataManager.save(saveContext);
        savedEntries.stream()
                .filter(e -> e.getStatus() == DictionaryEntryStatus.PENDING_REVIEW)
                .map(DictionaryEntry::getId)
                .forEach(glossaryTermApprovalCoordinator::afterEntrySaved);
        return new ImportResult(inserted, updated, skipped);
    }

    private void applyRow(DictionaryEntry entity, ParsedRow row) {
        entity.setPreferred(row.preferred());
        entity.setVariants(row.variants());
        entity.setRule(row.rule());
        entity.setComment(row.comment());
        if (row.severity() != null) {
            entity.setSeverity(com.digitilius.editoriallab.entity.FindingSeverity.fromId(row.severity()));
        } else {
            entity.setSeverity(null);
        }
        entity.setStatus(row.status());
    }

    private Map<String, DictionaryEntry> loadExistingByKey(Dictionary dictionary) {
        List<DictionaryEntry> entries = dataManager.load(DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e where e.dictionary.id = :dictionaryId")
                .parameter("dictionaryId", dictionary.getId())
                .list();
        Map<String, DictionaryEntry> map = new HashMap<>();
        for (DictionaryEntry entry : entries) {
            map.put(DictionaryTermNormalization.normalizeKey(entry.getTerm()), entry);
        }
        return map;
    }
}