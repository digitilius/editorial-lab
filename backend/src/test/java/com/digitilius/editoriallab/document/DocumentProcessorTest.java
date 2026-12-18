// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentProcessorTest {

    private static final String EXPECTED_EXAMPLE_PLAIN_TEXT =
            "Почему Kafka не очередь\n\n"
                    + "В версии 3.7 появился KRaft.\n\n"
                    + "без ZooKeeper\n\n"
                    + "Рис. 1. Кластер на KRaft";

    private static final Pattern BLOCK_ID = Pattern.compile("^b_[0-9a-z]{10}$");

    private ObjectMapper objectMapper;
    private DocumentProcessor processor;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder().build();
        processor = new DocumentProcessor(objectMapper);
    }

    @Test
    void exampleFromContractPassesUnchangedWithPlainTextAndRanges() throws Exception {
        String json = load("document-example.json");
        NormalizedDocument result = processor.normalize(json);

        assertThat(result.blockIdsChanged()).isFalse();
        assertThat(result.plainText()).isEqualTo(EXPECTED_EXAMPLE_PLAIN_TEXT);
        assertThat(collectBlockIds(result.document())).containsExactly(
                "b_h1a0000001",
                "b_p1a0000002",
                "b_l1a0000003",
                "b_i1a0000004",
                "b_p1a0000005",
                "b_f1a0000006",
                "b_c1a0000007");

        assertBlockRange(result, "b_h1a0000001", "Почему Kafka не очередь");
        assertBlockRange(result, "b_p1a0000002", "В версии 3.7 появился KRaft.");
        assertBlockRange(result, "b_p1a0000005", "без ZooKeeper");
        assertBlockRange(result, "b_c1a0000007", "Рис. 1. Кластер на KRaft");

        assertThat(result.blockRanges().get("b_h1a0000001").start()).isZero();
        assertThat(result.blockRanges().get("b_p1a0000002").start())
                .isEqualTo(EXPECTED_EXAMPLE_PLAIN_TEXT.indexOf("В версии"));
    }

    @Test
    void duplicateBlockIdKeepsFirstAndReplacesSecond() throws Exception {
        NormalizedDocument result = processor.normalize(load("duplicate-block-ids.json"));

        assertThat(result.blockIdsChanged()).isTrue();
        List<String> paragraphIds = paragraphBlockIds(result.document());
        assertThat(paragraphIds).hasSize(2);
        assertThat(paragraphIds.get(0)).isEqualTo("b_dup0000001");
        assertThat(paragraphIds.get(1)).isNotEqualTo("b_dup0000001");
        assertThat(paragraphIds.get(1)).matches(BLOCK_ID);
    }

    @Test
    void splitKeepsLeftBlockIdAndAssignsRight() throws Exception {
        NormalizedDocument result = processor.normalize(load("split-paragraph.json"));

        assertThat(result.blockIdsChanged()).isTrue();
        List<String> ids = paragraphBlockIds(result.document());
        assertThat(ids.get(0)).isEqualTo("b_left000001");
        assertThat(ids.get(1)).matches(BLOCK_ID).isNotEqualTo("b_left000001");
    }

    @Test
    void mergeCaseLeavesUpperBlockIdUnchanged() throws Exception {
        NormalizedDocument result = processor.normalize(load("merge-paragraph.json"));

        assertThat(result.blockIdsChanged()).isFalse();
        assertThat(paragraphBlockIds(result.document())).containsExactly("b_upper00001");
    }

    @Test
    void replacesEmptyMalformedAndMissingIdsIncludingNestedBlocks() throws Exception {
        NormalizedDocument result = processor.normalize(load("bad-block-ids-nested.json"));

        assertThat(result.blockIdsChanged()).isTrue();
        for (String id : collectBlockIds(result.document())) {
            assertThat(id).matches(BLOCK_ID);
        }
        assertThat(collectBlockIds(result.document())).doesNotHaveDuplicates();
    }

    @Test
    void unknownNodeTypeThrowsUnknownNode() {
        assertThatThrownBy(() -> processor.normalize(load("unknown-node.json")))
                .isInstanceOfSatisfying(
                        DocumentValidationException.class,
                        ex -> {
                            assertThat(ex.getCode()).isEqualTo(DocumentErrorCode.UNKNOWN_NODE);
                            assertThat(ex.getDetails()).isNotEmpty();
                            assertThat(ex.getDetails().getFirst().pointer()).contains("type");
                        });
    }

    @Test
    void unknownMarkThrowsUnknownNode() {
        assertThatThrownBy(() -> processor.normalize(load("unknown-mark.json")))
                .isInstanceOfSatisfying(
                        DocumentValidationException.class,
                        ex -> {
                            assertThat(ex.getCode()).isEqualTo(DocumentErrorCode.UNKNOWN_NODE);
                            assertThat(ex.getDetails().getFirst().pointer()).contains("/marks/");
                        });
    }

    @Test
    void schemaVersionTwoThrowsSchemaVersion() {
        assertThatThrownBy(() -> processor.normalize(load("schema-version-2.json")))
                .isInstanceOfSatisfying(
                        DocumentValidationException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(DocumentErrorCode.SCHEMA_VERSION));
    }

    @Test
    void missingSchemaVersionThrowsSchemaVersion() throws Exception {
        JsonNode doc = objectMapper.readTree(load("document-example.json"));
        ((tools.jackson.databind.node.ObjectNode) doc.get("attrs")).remove("schemaVersion");

        assertThatThrownBy(() -> processor.normalize(doc))
                .isInstanceOfSatisfying(
                        DocumentValidationException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(DocumentErrorCode.SCHEMA_VERSION));
    }

    @Test
    void schemaViolationHeadingLevelSevenThrowsValidation() {
        assertThatThrownBy(() -> processor.normalize(load("heading-level-7.json")))
                .isInstanceOfSatisfying(
                        DocumentValidationException.class,
                        ex -> {
                            assertThat(ex.getCode()).isEqualTo(DocumentErrorCode.VALIDATION);
                            assertThat(ex.getDetails()).isNotEmpty();
                        });
    }

    @Test
    void hardBreakAndSurrogatePairEmojiUseUtf16Ranges() throws Exception {
        NormalizedDocument result = processor.normalize(load("hardbreak-emoji.json"));

        assertThat(result.plainText()).isEqualTo("line1\n😀");
        IntRange range = result.blockRanges().get("b_emoji00001");
        assertThat(range.start()).isZero();
        assertThat(range.end() - range.start()).isEqualTo(8);
        assertThat(result.plainText().substring(range.start(), range.end())).isEqualTo("line1\n😀");
        assertThat("😀".length()).isEqualTo(2);
    }

    @Test
    void canonicalHashIgnoresKeyOrderAndWhitespace() throws Exception {
        NormalizedDocument canonical = processor.normalize(load("document-example.json"));
        NormalizedDocument reordered = processor.normalize(load("document-example-reordered.json"));

        CanonicalJson hashes = processor.canonicalJson();
        String hash1 = hashes.sha256Hex(canonical.document());
        String hash2 = hashes.sha256Hex(reordered.document());
        assertThat(hash1).isEqualTo(hash2);

        JsonNode mutated = canonical.document().deepCopy();
        tools.jackson.databind.node.ArrayNode content =
                (tools.jackson.databind.node.ArrayNode) mutated.get("content");
        tools.jackson.databind.node.ObjectNode heading =
                (tools.jackson.databind.node.ObjectNode) content.get(0);
        tools.jackson.databind.node.ArrayNode headingContent =
                (tools.jackson.databind.node.ArrayNode) heading.get("content");
        ((tools.jackson.databind.node.ObjectNode) headingContent.get(0))
                .put("text", "Почему Kafka не очередь!");
        assertThat(hashes.sha256Hex(mutated)).isNotEqualTo(hash1);
    }

    @Test
    void malformedJsonThrowsValidation() {
        assertThatThrownBy(() -> processor.normalize("{not json"))
                .isInstanceOfSatisfying(
                        DocumentValidationException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(DocumentErrorCode.VALIDATION));
    }

    @Test
    void indexCommittedDocumentMatchesNormalizePlainTextAndRanges() throws Exception {
        String json = load("document-example.json");
        NormalizedDocument normalized = processor.normalize(json);
        DocumentTextIndex index = processor.indexCommittedDocument(normalized.json());

        assertThat(index.plainText()).isEqualTo(normalized.plainText());
        assertThat(index.blockRanges()).isEqualTo(normalized.blockRanges());
        assertThat(index.blocks()).hasSize(4);
        assertThat(index.blocks().get(0).blockId()).isEqualTo("b_h1a0000001");
        assertThat(index.blocks().get(1).blockId()).isEqualTo("b_p1a0000002");
        assertThat(index.blocksById()).hasSize(4);
    }

    @Test
    void blockTextIgnoresMarks() throws Exception {
        NormalizedDocument result = processor.normalize(load("document-example.json"));
        JsonNode paragraph = result.document().get("content").get(1);
        assertThat(PlainTextExtractor.blockText(paragraph)).isEqualTo("В версии 3.7 появился KRaft.");
    }

    private static void assertBlockRange(NormalizedDocument doc, String blockId, String expectedSlice) {
        IntRange range = doc.blockRanges().get(blockId);
        assertThat(range).isNotNull();
        assertThat(doc.plainText().substring(range.start(), range.end())).isEqualTo(expectedSlice);
    }

    private static List<String> paragraphBlockIds(JsonNode document) {
        List<String> ids = new ArrayList<>();
        collectParagraphIds(document, ids);
        return ids;
    }

    private static void collectParagraphIds(JsonNode node, List<String> ids) {
        if (!node.isObject()) {
            return;
        }
        if ("paragraph".equals(node.path("type").asString())) {
            ids.add(node.path("attrs").path("blockId").asString());
        }
        JsonNode content = node.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode child : content) {
                collectParagraphIds(child, ids);
            }
        }
    }

    private static List<String> collectBlockIds(JsonNode document) {
        List<String> ids = new ArrayList<>();
        collectBlockIdsRecursive(document, ids);
        return ids;
    }

    private static void collectBlockIdsRecursive(JsonNode node, List<String> ids) {
        if (!node.isObject()) {
            return;
        }
        String type = node.path("type").asString();
        if (!DocumentContract.WITHOUT_BLOCK_ID.contains(type) && node.has("attrs")) {
            JsonNode id = node.path("attrs").path("blockId");
            if (id.isString()) {
                ids.add(id.asString());
            }
        }
        JsonNode content = node.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode child : content) {
                collectBlockIdsRecursive(child, ids);
            }
        }
    }

    private String load(String fileName) throws IOException {
        String path = "/documents/" + fileName;
        try (InputStream in = getClass().getResourceAsStream(path)) {
            assertThat(in).as("fixture %s", path).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}