// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.writer;

import com.digitilius.editoriallab.document.DocumentProcessor;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

class WriterDestampApplierTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final DocumentProcessor documentProcessor = new DocumentProcessor(MAPPER);
    private final WriterDestampApplier applier = new WriterDestampApplier(documentProcessor, MAPPER);

    @Test
    void replacesQuoteInSingleTextNode() throws Exception {
        ObjectNode doc = paragraphDoc("b_p1", "Hello KRaft world");
        ObjectNode destamp = MAPPER.createObjectNode();
        destamp.putArray("changes")
                .addObject()
                .put("blockId", "b_p1")
                .put("quote", "KRaft")
                .put("replacement", "CRAFT");

        JsonNode result = applier.applyChanges(doc, destamp);
        assertThat(documentProcessor.indexCommittedDocument(result).plainText()).isEqualTo("Hello CRAFT world");
    }

    @Test
    void replacesQuoteAcrossMultipleTextNodesKeepingFirstMarks() throws Exception {
        ObjectNode doc = MAPPER.readValue(
                """
                {"type":"doc","attrs":{"schemaVersion":1},"content":[{
                  "type":"paragraph","attrs":{"blockId":"b_p1"},
                  "content":[
                    {"type":"text","text":"K"},
                    {"type":"text","marks":[{"type":"bold"}],"text":"Raft"}
                  ]
                }]}
                """,
                ObjectNode.class);
        ObjectNode destamp = MAPPER.createObjectNode();
        destamp.putArray("changes")
                .addObject()
                .put("blockId", "b_p1")
                .put("quote", "KRaft")
                .put("replacement", "X");

        JsonNode result = applier.applyChanges(doc, destamp);
        assertThat(documentProcessor.indexCommittedDocument(result).plainText()).isEqualTo("X");
    }

    @Test
    void skipsUnresolvedQuote() throws Exception {
        ObjectNode doc = paragraphDoc("b_p1", "no match here");
        ObjectNode destamp = MAPPER.createObjectNode();
        destamp.putArray("changes")
                .addObject()
                .put("blockId", "b_p1")
                .put("quote", "missing")
                .put("replacement", "X");

        JsonNode result = applier.applyChanges(doc, destamp);
        assertThat(documentProcessor.indexCommittedDocument(result).plainText()).isEqualTo("no match here");
    }

    private static ObjectNode paragraphDoc(String blockId, String plain) throws Exception {
        return MAPPER.readValue(
                """
                {"type":"doc","attrs":{"schemaVersion":1},"content":[{
                  "type":"paragraph","attrs":{"blockId":"%s"},
                  "content":[{"type":"text","text":"%s"}]
                }]}
                """.formatted(blockId, plain),
                ObjectNode.class);
    }
}