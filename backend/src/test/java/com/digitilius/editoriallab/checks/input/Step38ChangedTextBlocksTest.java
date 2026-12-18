// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.TextVersion;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class Step38ChangedTextBlocksTest {

    private static final String NESTED_PARAGRAPH_ID = "b_p1a0000005";

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    CheckInputService checkInputService;

    @Autowired
    ObjectMapper objectMapper;

    @Test
    void sameVersionYieldsEmptySet() throws Exception {
        TextVersion version = versionFrom(loadExampleDocument());

        assertThat(ChangedTextBlocks.between(version, version, checkInputService)).isEmpty();
    }

    @Test
    void nestedParagraphEditDetectsLeafBlockId() throws Exception {
        String baselineJson = loadExampleDocument();
        String changedJson = withNestedParagraphText(baselineJson, "изменённый текст");

        TextVersion baseline = versionFrom(baselineJson);
        TextVersion current = versionFrom(changedJson);

        assertThat(ChangedTextBlocks.between(baseline, current, checkInputService))
                .containsExactly(NESTED_PARAGRAPH_ID);
    }

    @Test
    void addedParagraphAppearsInSet() throws Exception {
        String baselineJson = loadExampleDocument();
        String withExtra = addParagraph(baselineJson, "b_p9z0000009", "Новый абзац");

        TextVersion baseline = versionFrom(baselineJson);
        TextVersion current = versionFrom(withExtra);

        assertThat(ChangedTextBlocks.between(baseline, current, checkInputService))
                .contains("b_p9z0000009");
    }

    @Test
    void removedParagraphIsOmitted() throws Exception {
        String full = loadExampleDocument();
        String withoutNested = removeBlockWithId(full, NESTED_PARAGRAPH_ID);

        TextVersion baseline = versionFrom(full);
        TextVersion current = versionFrom(withoutNested);

        assertThat(ChangedTextBlocks.between(baseline, current, checkInputService)).isEmpty();
    }

    @Test
    void topLevelParagraphEdit() throws Exception {
        String baselineJson = loadExampleDocument();
        String changedJson = withTopLevelParagraphText(baselineJson, "Другой текст.");

        TextVersion baseline = versionFrom(baselineJson);
        TextVersion current = versionFrom(changedJson);

        assertThat(ChangedTextBlocks.between(baseline, current, checkInputService))
                .containsExactly("b_p1a0000002");
    }

    private TextVersion versionFrom(String documentJson) throws IOException {
        NormalizedDocument normalized = documentProcessor.normalize(documentJson);
        TextVersion version = new TextVersion();
        version.setDocument(normalized.json());
        version.setPlainText(normalized.plainText());
        return version;
    }

    private String withNestedParagraphText(String json, String newText) throws IOException {
        JsonNode root = objectMapper.readTree(json);
        ArrayNode content = (ArrayNode) root.get("content");
        for (JsonNode node : content) {
            if ("bulletList".equals(node.get("type").asString())) {
                JsonNode paragraph = node.path("content").get(0).path("content").get(0);
                ((ArrayNode) paragraph.get("content")).removeAll();
                ((ArrayNode) paragraph.get("content"))
                        .add(objectMapper.createObjectNode().put("type", "text").put("text", newText));
            }
        }
        return objectMapper.writeValueAsString(root);
    }

    private String withTopLevelParagraphText(String json, String newText) throws IOException {
        JsonNode root = objectMapper.readTree(json);
        ArrayNode content = (ArrayNode) root.get("content");
        for (JsonNode node : content) {
            if ("paragraph".equals(node.get("type").asString())
                    && "b_p1a0000002".equals(node.path("attrs").path("blockId").asString())) {
                ((ArrayNode) node.get("content")).removeAll();
                ((ArrayNode) node.get("content"))
                        .add(objectMapper.createObjectNode().put("type", "text").put("text", newText));
            }
        }
        return objectMapper.writeValueAsString(root);
    }

    private String addParagraph(String json, String blockId, String text) throws IOException {
        JsonNode root = objectMapper.readTree(json);
        ArrayNode content = (ArrayNode) root.get("content");
        content.add(objectMapper.createObjectNode()
                .put("type", "paragraph")
                .set("attrs", objectMapper.createObjectNode().put("blockId", blockId))
                .set("content", objectMapper.createArrayNode()
                        .add(objectMapper.createObjectNode().put("type", "text").put("text", text))));
        return objectMapper.writeValueAsString(root);
    }

    private String removeBlockWithId(String json, String blockId) throws IOException {
        JsonNode root = objectMapper.readTree(json);
        ArrayNode content = (ArrayNode) root.get("content");
        for (int i = 0; i < content.size(); i++) {
            JsonNode node = content.get(i);
            if ("bulletList".equals(node.get("type").asString())) {
                content.remove(i);
                break;
            }
        }
        return objectMapper.writeValueAsString(root);
    }

    private String loadExampleDocument() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}