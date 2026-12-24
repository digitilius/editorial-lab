// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.dictionary;

import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.FindingSeverity;
import com.digitilius.editoriallab.view.styleguide.StyleguideMarkdownIo;
import com.opencsv.CSVReader;
import com.opencsv.CSVWriter;
import com.opencsv.exceptions.CsvException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

public final class DictionarySpreadsheetIo {

    private static final String SHEET_GLOSSARY = "Глоссарий";
    private static final String EXPORT_HEADER_TERM = "term";
    private static final String EXPORT_HEADER_PREFERRED = "preferred";
    private static final String EXPORT_HEADER_VARIANTS = "variants";
    private static final String EXPORT_HEADER_RULE = "rule";
    private static final String EXPORT_HEADER_COMMENT = "comment";
    private static final String EXPORT_HEADER_SEVERITY = "severity";
    private static final String EXPORT_HEADER_STATUS = "status";
    private static final String ALLOWED_VARIANTS_LABEL = "Допустимые варианты";
    private static final Pattern VARIANT_SPLIT = Pattern.compile("\\s*[,;]\\s*|\\s+/\\s+|\\n");
    private static final Pattern INTERNAL_WS = Pattern.compile("\\s+");
    private static final List<String> EXPORT_HEADERS = List.of(
            EXPORT_HEADER_TERM,
            EXPORT_HEADER_PREFERRED,
            EXPORT_HEADER_VARIANTS,
            EXPORT_HEADER_RULE,
            EXPORT_HEADER_COMMENT,
            EXPORT_HEADER_SEVERITY,
            EXPORT_HEADER_STATUS);

    private DictionarySpreadsheetIo() {}

    public record ParsedRow(
            String term,
            String preferred,
            String variants,
            String rule,
            String comment,
            Integer severity,
            DictionaryEntryStatus status) {}

    public static List<ParsedRow> parseImport(InputStream inputStream, String fileName) throws IOException {
        if (fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            return parseXlsx(inputStream);
        }
        return parseCsv(inputStream);
    }

    public static byte[] exportCsv(List<ParsedRow> rows) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        buffer.write(0xEF);
        buffer.write(0xBB);
        buffer.write(0xBF);
        try (CSVWriter writer = new CSVWriter(new OutputStreamWriter(buffer, StandardCharsets.UTF_8), ';',
                CSVWriter.DEFAULT_QUOTE_CHARACTER, CSVWriter.DEFAULT_ESCAPE_CHARACTER, CSVWriter.DEFAULT_LINE_END)) {
            writer.writeNext(EXPORT_HEADERS.toArray(String[]::new));
            for (ParsedRow row : rows) {
                writer.writeNext(exportCells(row));
            }
        }
        return buffer.toByteArray();
    }

    public static byte[] exportXlsx(List<ParsedRow> rows) throws IOException {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Glossary");
            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < EXPORT_HEADERS.size(); i++) {
                headerRow.createCell(i).setCellValue(EXPORT_HEADERS.get(i));
            }
            int rowIndex = 1;
            for (ParsedRow row : rows) {
                String[] cells = exportCells(row);
                Row dataRow = sheet.createRow(rowIndex++);
                for (int i = 0; i < cells.length; i++) {
                    dataRow.createCell(i).setCellValue(cells[i] == null ? "" : cells[i]);
                }
            }
            workbook.write(buffer);
            return buffer.toByteArray();
        }
    }

    public static String sanitizeExportFileName(String name) {
        return StyleguideMarkdownIo.sanitizeExportFileName(name);
    }

    private static String[] exportCells(ParsedRow row) {
        return new String[] {
                nullToEmpty(row.term()),
                nullToEmpty(row.preferred()),
                nullToEmpty(row.variants()),
                nullToEmpty(row.rule()),
                nullToEmpty(row.comment()),
                row.severity() == null ? "" : row.severity().toString(),
                row.status() == null ? DictionaryEntryStatus.APPROVED.getId() : row.status().getId()
        };
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static List<ParsedRow> parseCsv(InputStream inputStream) throws IOException {
        byte[] bytes = inputStream.readAllBytes();
        if (bytes.length >= 3 && bytes[0] == (byte) 0xEF && bytes[1] == (byte) 0xBB && bytes[2] == (byte) 0xBF) {
            bytes = java.util.Arrays.copyOfRange(bytes, 3, bytes.length);
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        char delimiter = sniffDelimiter(text);
        List<String[]> all;
        try (CSVReader reader = new com.opencsv.CSVReaderBuilder(
                        new InputStreamReader(new java.io.ByteArrayInputStream(bytes), StandardCharsets.UTF_8))
                .withCSVParser(new com.opencsv.CSVParserBuilder().withSeparator(delimiter).build())
                .build()) {
            try {
                all = reader.readAll();
            } catch (CsvException ex) {
                throw new IOException("Failed to parse CSV", ex);
            }
        }
        if (all.isEmpty()) {
            return List.of();
        }
        int headerIndex = firstNonEmptyRowIndex(all);
        if (headerIndex < 0) {
            return List.of();
        }
        return parseDataRows(all.get(headerIndex), all.subList(headerIndex + 1, all.size()));
    }

    private static char sniffDelimiter(String text) {
        String firstLine = text.lines().findFirst().orElse("");
        int semicolons = countChar(firstLine, ';');
        int commas = countChar(firstLine, ',');
        return semicolons > commas ? ';' : ',';
    }

    private static int countChar(String line, char ch) {
        int count = 0;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == ch) {
                count++;
            }
        }
        return count;
    }

    private static int firstNonEmptyRowIndex(List<String[]> rows) {
        for (int i = 0; i < rows.size(); i++) {
            if (rowHasContent(rows.get(i))) {
                return i;
            }
        }
        return -1;
    }

    private static boolean rowHasContent(String[] cells) {
        if (cells == null) {
            return false;
        }
        for (String cell : cells) {
            if (cell != null && !cell.isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static List<ParsedRow> parseXlsx(InputStream inputStream) throws IOException {
        try (Workbook workbook = new XSSFWorkbook(inputStream)) {
            Sheet sheet = workbook.getSheet(SHEET_GLOSSARY);
            if (sheet == null) {
                sheet = workbook.getNumberOfSheets() > 0 ? workbook.getSheetAt(0) : null;
            }
            if (sheet == null) {
                return List.of();
            }
            DataFormatter formatter = new DataFormatter();
            int headerRowIndex = firstNonEmptySheetRow(sheet, formatter);
            if (headerRowIndex < 0) {
                return List.of();
            }
            Row headerRow = sheet.getRow(headerRowIndex);
            List<String> headers = readRow(headerRow, formatter);
            List<String[]> dataRows = new ArrayList<>();
            for (int r = headerRowIndex + 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                String[] cells = readRow(row, formatter).toArray(String[]::new);
                if (rowHasContent(cells)) {
                    dataRows.add(cells);
                }
            }
            return parseDataRows(headers.toArray(String[]::new), dataRows);
        }
    }

    private static int firstNonEmptySheetRow(Sheet sheet, DataFormatter formatter) {
        for (int r = 0; r <= sheet.getLastRowNum(); r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                continue;
            }
            String[] cells = readRow(row, formatter).toArray(String[]::new);
            if (rowHasContent(cells)) {
                return r;
            }
        }
        return -1;
    }

    private static List<String> readRow(Row row, DataFormatter formatter) {
        int last = row.getLastCellNum();
        if (last < 0) {
            return List.of();
        }
        List<String> values = new ArrayList<>(last);
        for (int c = 0; c < last; c++) {
            Cell cell = row.getCell(c);
            values.add(cell == null ? "" : formatter.formatCellValue(cell));
        }
        return values;
    }

    private static List<ParsedRow> parseDataRows(String[] headerCells, List<String[]> dataRows) {
        ColumnMap columnMap = ColumnMap.fromHeaders(headerCells);
        List<ParsedRow> parsed = new ArrayList<>();
        for (String[] cells : dataRows) {
            ParsedRow row = columnMap.toParsedRow(cells);
            if (row != null) {
                parsed.add(row);
            } else if (rowHasContent(cells)) {
                // Non-empty row without a term: keep it so the import counts it as skipped.
                parsed.add(new ParsedRow("", null, null, null, null, null, null));
            }
        }
        return parsed;
    }

    private enum LogicalField {
        TERM,
        PREFERRED,
        FORBIDDEN_VARIANTS,
        ALLOWED_VARIANTS,
        RULE,
        COMMENT,
        SEVERITY,
        STATUS
    }

    private static final class ColumnMap {

        private final Map<Integer, LogicalField> indexToField = new HashMap<>();
        private final Map<Integer, String> indexToExtraHeader = new HashMap<>();

        static ColumnMap fromHeaders(String[] headers) {
            ColumnMap map = new ColumnMap();
            for (int i = 0; i < headers.length; i++) {
                String header = headers[i] == null ? "" : headers[i].trim();
                if (header.isEmpty()) {
                    continue;
                }
                LogicalField field = resolveLogicalField(header);
                if (field != null) {
                    map.indexToField.put(i, field);
                } else {
                    map.indexToExtraHeader.put(i, header);
                }
            }
            return map;
        }

        ParsedRow toParsedRow(String[] cells) {
            String term = null;
            String preferred = null;
            String forbiddenRaw = null;
            String allowedRaw = null;
            String rule = null;
            String comment = null;
            String severityRaw = null;
            String statusRaw = null;
            List<String> extraCommentLines = new ArrayList<>();

            int max = Math.max(cells.length, maxIndex() + 1);
            for (int i = 0; i < max; i++) {
                String value = i < cells.length ? cells[i] : null;
                if (value == null || value.isBlank()) {
                    continue;
                }
                value = value.trim();
                LogicalField field = indexToField.get(i);
                if (field == LogicalField.TERM) {
                    term = value;
                } else if (field == LogicalField.PREFERRED) {
                    preferred = value;
                } else if (field == LogicalField.FORBIDDEN_VARIANTS) {
                    forbiddenRaw = value;
                } else if (field == LogicalField.ALLOWED_VARIANTS) {
                    allowedRaw = value;
                } else if (field == LogicalField.RULE) {
                    rule = value;
                } else if (field == LogicalField.COMMENT) {
                    comment = value;
                } else if (field == LogicalField.SEVERITY) {
                    severityRaw = value;
                } else if (field == LogicalField.STATUS) {
                    statusRaw = value;
                } else if (indexToExtraHeader.containsKey(i)) {
                    extraCommentLines.add(indexToExtraHeader.get(i) + ": " + value);
                }
            }

            if (term == null || term.isBlank()) {
                return null;
            }

            String variants = joinVariants(forbiddenRaw);
            StringBuilder commentBuilder = new StringBuilder();
            if (comment != null && !comment.isBlank()) {
                commentBuilder.append(comment.trim());
            }
            if (allowedRaw != null && !allowedRaw.isBlank()) {
                appendCommentLine(commentBuilder, ALLOWED_VARIANTS_LABEL + ": " + allowedRaw.trim());
            }
            for (String line : extraCommentLines) {
                appendCommentLine(commentBuilder, line);
            }
            String mergedComment = commentBuilder.isEmpty() ? null : commentBuilder.toString();

            Integer severity = parseSeverity(severityRaw);
            DictionaryEntryStatus status = parseStatus(statusRaw);

            return new ParsedRow(
                    INTERNAL_WS.matcher(term).replaceAll(" "),
                    preferred,
                    variants,
                    rule,
                    mergedComment,
                    severity,
                    status);
        }

        private int maxIndex() {
            int max = -1;
            for (Integer i : indexToField.keySet()) {
                max = Math.max(max, i);
            }
            for (Integer i : indexToExtraHeader.keySet()) {
                max = Math.max(max, i);
            }
            return max;
        }
    }

    private static LogicalField resolveLogicalField(String header) {
        String normalized = normalizeHeader(header);
        return switch (normalized) {
            case "term", "термин", "termin", "source" -> LogicalField.TERM;
            case "preferred", "translation", "предпочтительный", "перевод", "русскийпереводосновной" ->
                    LogicalField.PREFERRED;
            case "variants", "варианты", "forbidden", "нежелательныеошибочныепереводы" ->
                    LogicalField.FORBIDDEN_VARIANTS;
            case "допустимыеварианты" -> LogicalField.ALLOWED_VARIANTS;
            case "rule", "правило" -> LogicalField.RULE;
            case "comment", "комментарий", "примечание" -> LogicalField.COMMENT;
            case "severity", "важность", "серьезность", "серьёзность" -> LogicalField.SEVERITY;
            case "status", "статус" -> LogicalField.STATUS;
            default -> {
                if (header.contains("Термин") && header.contains("EN")) {
                    yield LogicalField.TERM;
                }
                if (header.contains("Русский перевод")) {
                    yield LogicalField.PREFERRED;
                }
                if (header.contains("Нежелательные") || header.contains("ошибочные переводы")) {
                    yield LogicalField.FORBIDDEN_VARIANTS;
                }
                if (header.contains("Допустимые варианты")) {
                    yield LogicalField.ALLOWED_VARIANTS;
                }
                yield null;
            }
        };
    }

    private static String normalizeHeader(String header) {
        String lower = header.toLowerCase(Locale.ROOT).trim().replace('ё', 'е');
        StringBuilder compact = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            if (Character.isLetterOrDigit(ch) || ch == '_') {
                compact.append(ch);
            }
        }
        return compact.toString();
    }

    private static void appendCommentLine(StringBuilder builder, String line) {
        if (line == null || line.isBlank()) {
            return;
        }
        if (!builder.isEmpty()) {
            builder.append('\n');
        }
        builder.append(line);
    }

    private static String joinVariants(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String[] parts = VARIANT_SPLIT.split(raw.trim());
        List<String> lines = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && !lines.contains(trimmed)) {
                lines.add(trimmed);
            }
        }
        if (lines.isEmpty()) {
            return null;
        }
        return String.join("\n", lines);
    }

    private static Integer parseSeverity(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            int value = Integer.parseInt(raw.trim());
            return FindingSeverity.fromId(value) != null ? value : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static DictionaryEntryStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return DictionaryEntryStatus.APPROVED;
        }
        String normalized = normalizeHeader(raw);
        return switch (normalized) {
            case "approved", "утвержден", "утвержён", "ok" -> DictionaryEntryStatus.APPROVED;
            case "pendingreview", "pending", "насогласовании", "нарешении", "нарешение", "черновик" ->
                    DictionaryEntryStatus.PENDING_REVIEW;
            case "archived", "архив" -> DictionaryEntryStatus.ARCHIVED;
            default -> DictionaryEntryStatus.PENDING_REVIEW;
        };
    }

    public static ParsedRow fromEntry(
            String term,
            String preferred,
            String variants,
            String rule,
            String comment,
            Integer severity,
            DictionaryEntryStatus status) {
        return new ParsedRow(term, preferred, variants, rule, comment, severity, status);
    }
}