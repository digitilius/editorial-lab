// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Coverage gate: every operation of the contract is mapped in the application under {@code /api/v1}, and the
 * application maps no operation that the contract does not declare. Paths are compared by shape, with every path
 * variable written as {@code {}}.
 */
@SpringBootTest
@ActiveProfiles("test")
class ContractCoverageTest {

    private static final String SERVER_PREFIX = "/api/v1";
    private static final Set<String> HTTP_METHODS = Set.of("get", "put", "post", "delete", "patch");

    @Autowired
    List<RequestMappingHandlerMapping> handlerMappings;

    @Test
    void everyContractOperationIsMappedAndNothingElseUnderApiV1() throws Exception {
        Set<String> contract = contractOperations();
        Set<String> mapped = mappedOperations();

        assertThat(contract).as("operations read from the contract").hasSizeGreaterThan(50);
        Set<String> missing = new TreeSet<>(contract);
        missing.removeAll(mapped);
        Set<String> extra = new TreeSet<>(mapped);
        extra.removeAll(contract);

        assertThat(missing).as("contract operations without a handler").isEmpty();
        assertThat(extra).as("handlers under " + SERVER_PREFIX + " that the contract does not declare").isEmpty();
    }

    private static Set<String> contractOperations() throws Exception {
        String specPath = System.getProperty("openapi.derived.spec");
        assertThat(specPath).as("system property openapi.derived.spec").isNotBlank();
        JsonNode spec = new ObjectMapper().readTree(Path.of(specPath));
        Set<String> operations = new TreeSet<>();
        for (Map.Entry<String, JsonNode> path : spec.path("paths").properties()) {
            for (String method : path.getValue().propertyNames()) {
                if (HTTP_METHODS.contains(method)) {
                    operations.add(method.toUpperCase() + " " + shape(SERVER_PREFIX + path.getKey()));
                }
            }
        }
        return operations;
    }

    private Set<String> mappedOperations() {
        Set<String> operations = new TreeSet<>();
        for (RequestMappingHandlerMapping mapping : handlerMappings) {
            for (RequestMappingInfo info : mapping.getHandlerMethods().keySet()) {
                if (info.getPathPatternsCondition() == null) {
                    continue;
                }
                for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                    if (!pattern.startsWith(SERVER_PREFIX + "/")) {
                        continue;
                    }
                    for (RequestMethod method : info.getMethodsCondition().getMethods()) {
                        operations.add(method.name() + " " + shape(pattern));
                    }
                }
            }
        }
        return operations;
    }

    private static String shape(String path) {
        return path.replaceAll("\\{[^/}]+}", "{}");
    }
}
