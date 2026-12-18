// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.util.List;

/**
 * Parses, validates and normalizes ProseMirror document JSON ({@code document-schema.md}).
 */
@Service("editlab_DocumentProcessor")
public class DocumentProcessor {

    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom;
    private final DocumentStructureChecker structureChecker;
    private final DocumentSchemaValidator schemaValidator;
    private final CanonicalJson canonicalJson;

    public DocumentProcessor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.secureRandom = new SecureRandom();
        this.structureChecker = new DocumentStructureChecker();
        this.schemaValidator = new DocumentSchemaValidator();
        this.canonicalJson = new CanonicalJson(objectMapper);
    }

    public NormalizedDocument normalize(String json) {
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (JacksonException e) {
            throw validation("Invalid JSON");
        }
        return normalize(root);
    }

    public NormalizedDocument normalize(JsonNode root) {
        requireDocRoot(root);
        checkSchemaVersion(root);
        JsonNode document = root.deepCopy();
        structureChecker.check(document);
        boolean blockIdsChanged = new BlockIdNormalizer(secureRandom).normalize(document);
        schemaValidator.validateOrThrow(document);
        PlainTextExtractor.PlainTextResult plain = new PlainTextExtractor().extract(document);
        String serialized = writeJson(document);
        return new NormalizedDocument(
                document,
                serialized,
                blockIdsChanged,
                plain.plainText(),
                plain.blockRanges());
    }

    /**
     * Derives plain text, per-block ranges, and ordered text blocks from a committed doc root.
     * Does not normalize blockIds or re-validate the full schema (version was validated at commit).
     */
    public DocumentTextIndex indexCommittedDocument(JsonNode docRoot) {
        requireDocRoot(docRoot);
        PlainTextExtractor.PlainTextResult extracted = new PlainTextExtractor().extract(docRoot);
        return new DocumentTextIndex(extracted.blocks(), extracted.plainText(), extracted.blockRanges());
    }

    public DocumentTextIndex indexCommittedDocument(String documentJson) {
        try {
            return indexCommittedDocument(objectMapper.readTree(documentJson));
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Invalid version document JSON", e);
        }
    }

    public CanonicalJson canonicalJson() {
        return canonicalJson;
    }

    private static void requireDocRoot(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw validation("Document root must be a JSON object");
        }
        JsonNode type = root.get("type");
        if (type == null || !type.isString() || !"doc".equals(type.asString())) {
            throw validation("Document type must be \"doc\"");
        }
    }

    private static void checkSchemaVersion(JsonNode root) {
        JsonNode attrs = root.get("attrs");
        if (attrs == null || !attrs.isObject()) {
            throw schemaVersion("doc.attrs.schemaVersion must be 1");
        }
        JsonNode version = attrs.get("schemaVersion");
        if (version == null || !version.isNumber() || version.intValue() != DocumentContract.SCHEMA_VERSION) {
            throw schemaVersion("doc.attrs.schemaVersion must be 1");
        }
    }

    private String writeJson(JsonNode document) {
        try {
            return objectMapper.writeValueAsString(document);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize document", e);
        }
    }

    private static DocumentValidationException validation(String message) {
        return new DocumentValidationException(DocumentErrorCode.VALIDATION, message);
    }

    private static DocumentValidationException schemaVersion(String message) {
        return new DocumentValidationException(
                DocumentErrorCode.SCHEMA_VERSION,
                message,
                List.of(new DocumentValidationDetail(message, "/attrs/schemaVersion")));
    }
}