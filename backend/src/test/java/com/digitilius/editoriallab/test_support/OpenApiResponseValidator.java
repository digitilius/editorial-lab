// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Validates an HTTP response of the API against the contract: the status code must be documented for the
 * operation, the content type must be one of the documented media types, and the body must match the schema of
 * that media type. The contract is read from the derived OpenAPI JSON (system property
 * {@code openapi.derived.spec}, see {@code prepareOpenApiSpec} in {@code build.gradle}).
 * <p>
 * Uses the same {@code com.networknt:json-schema-validator} 3.x (Jackson 3) as the document validation of the
 * application. The Atlassian {@code openapi-request-validator-core} 3.0.0 is not used: it needs the 2.x line of
 * that library (Jackson 2) and fails with {@code NoSuchMethodError} next to 3.x.
 * <p>
 * One rule goes beyond the operation's own responses: status 501 is accepted for every operation and validated
 * against {@code components.responses.NotImplemented}, because the contract states that operations that are not
 * implemented yet answer 501 NOT_IMPLEMENTED.
 */
public final class OpenApiResponseValidator {

    private static final String SCHEMAS_PREFIX = "#/components/schemas/";
    private static final String RESPONSES_PREFIX = "#/components/responses/";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final SchemaRegistry REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
    private static final JsonNode SPEC = loadSpec();
    private static final JsonNode COMPONENTS = SPEC.path("components");
    private static final Map<String, Schema> SCHEMA_CACHE = new ConcurrentHashMap<>();

    private OpenApiResponseValidator() {
    }

    /**
     * Fails unless the response is documented for {@code method} and {@code apiPath} (relative to the server URL,
     * e.g. {@code /articles/<uuid>}) and matches the documented schema.
     */
    public static void assertValid(String method, String apiPath, HttpResponse<String> response) {
        String label = method.toUpperCase() + " " + apiPath;
        Match match = findOperation(method.toLowerCase(), apiPath);
        if (match == null) {
            fail("The contract has no operation %s", label);
        }
        int status = response.statusCode();
        JsonNode responseSpec = resolveResponse(match.operation().path("responses").path(String.valueOf(status)));
        if (responseSpec.isMissingNode() && status == 501) {
            responseSpec = COMPONENTS.path("responses").path("NotImplemented");
        }
        if (responseSpec.isMissingNode()) {
            fail("Status %s is not documented for %s (operation %s)", status, label, match.template());
        }
        String body = response.body() == null ? "" : response.body();
        JsonNode content = responseSpec.path("content");
        if (!content.isObject() || content.isEmpty()) {
            assertThat(body).as("body of %s %s, documented without content", label, status).isEmpty();
            return;
        }
        String contentType = response.headers().firstValue("Content-Type")
                .map(value -> value.split(";")[0].trim().toLowerCase())
                .orElse("");
        JsonNode mediaSchema = content.path(contentType).path("schema");
        if (mediaSchema.isMissingNode()) {
            fail("Content type '%s' is not documented for %s status %s; documented: %s",
                    contentType, label, status, content.propertyNames());
        }
        String cacheKey = match.template() + " " + method + " " + status + " " + contentType;
        Schema schema = SCHEMA_CACHE.computeIfAbsent(cacheKey, key -> compile(mediaSchema));
        List<Error> errors = schema.validate(body, InputFormat.JSON);
        if (!errors.isEmpty()) {
            fail("Response of %s (status %s) does not match the contract: %s", label, status, errors);
        }
    }

    public static void assertValidGet(String apiPath, HttpResponse<String> response) {
        assertValid("get", apiPath, response);
    }

    public static void assertValidPost(String apiPath, HttpResponse<String> response) {
        assertValid("post", apiPath, response);
    }

    public static void assertValidPut(String apiPath, HttpResponse<String> response) {
        assertValid("put", apiPath, response);
    }

    public static void assertValidPatch(String apiPath, HttpResponse<String> response) {
        assertValid("patch", apiPath, response);
    }

    public static void assertValidDelete(String apiPath, HttpResponse<String> response) {
        assertValid("delete", apiPath, response);
    }

    /** Validates a JSON object against {@code components.schemas.SseEvent} (SSE {@code data:} payloads). */
    public static void assertValidSseEvent(String json) {
        JsonNode schemaNode = COMPONENTS.path("schemas").path("SseEvent");
        assertThat(schemaNode.isMissingNode()).as("components.schemas.SseEvent in the derived contract").isFalse();
        Schema schema = SCHEMA_CACHE.computeIfAbsent(SCHEMAS_PREFIX + "SseEvent", key -> compile(schemaNode));
        List<Error> errors = schema.validate(json, InputFormat.JSON);
        if (!errors.isEmpty()) {
            fail("SSE data does not match SseEvent: %s", errors);
        }
    }

    /**
     * Compiles the media schema inside a copy of the whole contract, so that {@code $ref} pointers such as
     * {@code #/components/schemas/Article} resolve (including recursive schemas) without inlining.
     */
    private static Schema compile(JsonNode mediaSchema) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        root.set("components", COMPONENTS);
        root.putArray("allOf").add(mediaSchema);
        return REGISTRY.getSchema(root.toString(), InputFormat.JSON);
    }

    private static JsonNode resolveResponse(JsonNode responseSpec) {
        if (responseSpec.has("$ref")) {
            String ref = responseSpec.get("$ref").asString();
            if (!ref.startsWith(RESPONSES_PREFIX)) {
                fail("Unsupported response reference: %s", ref);
            }
            return COMPONENTS.path("responses").path(ref.substring(RESPONSES_PREFIX.length()));
        }
        return responseSpec;
    }

    /** Finds the path template and operation; the template with the most literal segments wins. */
    private static Match findOperation(String method, String apiPath) {
        Match best = null;
        int bestLiterals = -1;
        for (Map.Entry<String, JsonNode> entry : SPEC.path("paths").properties()) {
            JsonNode operation = entry.getValue().path(method);
            if (operation.isMissingNode()) {
                continue;
            }
            int literals = matchLiterals(entry.getKey(), apiPath);
            if (literals > bestLiterals) {
                best = new Match(entry.getKey(), operation);
                bestLiterals = literals;
            }
        }
        return best;
    }

    /** Returns the number of literal segments when the path matches the template, otherwise -1. */
    private static int matchLiterals(String template, String actual) {
        String[] templateParts = template.split("/");
        String[] actualParts = actual.split("/");
        if (templateParts.length != actualParts.length) {
            return -1;
        }
        int literals = 0;
        for (int i = 0; i < templateParts.length; i++) {
            String segment = templateParts[i];
            if (segment.startsWith("{") && segment.endsWith("}")) {
                continue;
            }
            if (!segment.equals(actualParts[i])) {
                return -1;
            }
            literals++;
        }
        return literals;
    }

    private static JsonNode loadSpec() {
        String specPath = System.getProperty("openapi.derived.spec");
        assertThat(specPath).as("system property openapi.derived.spec").isNotBlank();
        try {
            return MAPPER.readTree(Path.of(specPath));
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot read the derived OpenAPI file " + specPath, exception);
        }
    }

    private record Match(String template, JsonNode operation) {
    }
}
