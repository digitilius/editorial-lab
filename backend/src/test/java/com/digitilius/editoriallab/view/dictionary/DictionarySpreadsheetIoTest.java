// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.dictionary;

import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.service.DictionaryEntryImportService;
import com.digitilius.editoriallab.service.DictionaryEntryImportService.ImportResult;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class DictionarySpreadsheetIoTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    DictionaryEntryImportService importService;

    private final List<Dictionary> dictionaries = new ArrayList<>();

    @Test
    void parsesBpmStyleCsvWithRussianHeaders() throws IOException {
        String csv = "\uFEFFТермин (EN);Русский перевод (основной);Нежелательные/ошибочные переводы;"
                + "Допустимые варианты;Статус\n"
                + "Case;Кейс;кейс;кейсы, судебное дело;утверждён\n"
                + "Process;;процесс;процедура;на решение\n";
        List<DictionarySpreadsheetIo.ParsedRow> rows =
                DictionarySpreadsheetIo.parseImport(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), "glossary.csv");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).term()).isEqualTo("Case");
        assertThat(rows.get(0).preferred()).isEqualTo("Кейс");
        assertThat(rows.get(0).variants()).contains("кейс");
        assertThat(rows.get(0).comment()).contains("Допустимые варианты:");
        assertThat(rows.get(0).status()).isEqualTo(DictionaryEntryStatus.APPROVED);
        assertThat(rows.get(1).status()).isEqualTo(DictionaryEntryStatus.PENDING_REVIEW);
    }

    @Test
    void parsesBpmStyleXlsxWithNamedSheets() throws IOException {
        byte[] xlsx = buildBpmWorkbook();
        List<DictionarySpreadsheetIo.ParsedRow> rows =
                DictionarySpreadsheetIo.parseImport(new ByteArrayInputStream(xlsx), "glossary.xlsx");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).term()).isEqualTo("Workflow");
        assertThat(rows.get(0).preferred()).isEqualTo("Процесс");
    }

    @Test
    void roundTripCsvPreservesCyrillicAndUpserts() throws IOException {
        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setName("Словарь тест");
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary = dataManager.save(dictionary);
        dictionaries.add(dictionary);

        String csv = "term;preferred;variants;rule;comment;severity;status\n"
                + "Term;Термин;вариант\n";
        ImportResult first = importService.importRows(
                dictionary, new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), "import.csv");
        assertThat(first.inserted()).isEqualTo(1);

        String csvUpdate = "term;preferred;variants;rule;comment;severity;status\n"
                + "term;Термин;вариант2\n"
                + "TERM;Термин;вариант3\n";
        ImportResult second = importService.importRows(
                dictionary, new ByteArrayInputStream(csvUpdate.getBytes(StandardCharsets.UTF_8)), "import.csv");
        assertThat(second.updated()).isEqualTo(1);

        List<DictionarySpreadsheetIo.ParsedRow> exportRows = List.of(
                DictionarySpreadsheetIo.fromEntry(
                        "Term", "Термин", "вариант3", null, null, null, DictionaryEntryStatus.APPROVED));
        byte[] exported = DictionarySpreadsheetIo.exportCsv(exportRows);
        assertThat(new String(exported, StandardCharsets.UTF_8)).contains("Термин");
        assertThat(DictionarySpreadsheetIo.sanitizeExportFileName("Словарь тест")).contains("Словарь");
    }

    private static byte[] buildBpmWorkbook() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            Sheet main = workbook.createSheet("Глоссарий");
            Row header = main.createRow(0);
            header.createCell(0).setCellValue("Термин (EN)");
            header.createCell(1).setCellValue("Русский перевод (основной)");
            header.createCell(2).setCellValue("Статус");
            Row data = main.createRow(1);
            data.createCell(0).setCellValue("Workflow");
            data.createCell(1).setCellValue("Процесс");
            data.createCell(2).setCellValue("утверждён");
            workbook.createSheet("На решение");
            workbook.createSheet("Источники");
            workbook.write(buffer);
            return buffer.toByteArray();
        }
    }

    @AfterEach
    void tearDown() {
        dictionaries.forEach(d -> dataManager.load(Dictionary.class).id(d.getId()).optional().ifPresent(dict -> {
            var entries = dataManager.load(com.digitilius.editoriallab.entity.DictionaryEntry.class)
                    .query("select e from editlab_DictionaryEntry e where e.dictionary.id = :id")
                    .parameter("id", dict.getId())
                    .list();
            dataManager.save(new SaveContext()
                    .removing(entries)
                    .removing(dict)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        }));
        dictionaries.clear();
    }
}