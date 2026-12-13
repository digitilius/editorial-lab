// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.document;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Validates normalized documents against {@code document.schema.json} on the classpath.
 */
final class DocumentSchemaValidator {

    private static final String SCHEMA_CLASSPATH = "com/digitilius/editoriallab/document/document.schema.json";

    private final Schema schema;

    DocumentSchemaValidator() {
        SchemaRegistry registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
        try (InputStream in =
                Thread.currentThread().getContextClassLoader().getResourceAsStream(SCHEMA_CLASSPATH)) {
            if (in == null) {
                throw new IllegalStateException("Classpath resource not found: " + SCHEMA_CLASSPATH);
            }
            schema = registry.getSchema(in, InputFormat.JSON);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load document JSON Schema", e);
        }
    }

    void validateOrThrow(JsonNode document) {
        List<Error> errors = schema.validate(document);
        if (errors.isEmpty()) {
            return;
        }
        List<DocumentValidationDetail> details = new ArrayList<>(errors.size());
        for (Error error : errors) {
            String pointer = error.getInstanceLocation().toString();
            details.add(new DocumentValidationDetail(error.getMessage(), pointer));
        }
        throw new DocumentValidationException(
                DocumentErrorCode.VALIDATION, "Document does not match JSON Schema", details);
    }
}