// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialMemory;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MemoryDecision;
import com.digitilius.editoriallab.entity.MemoryScope;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MemoryApiIntegrationTest extends FindingsApiIntegrationTest {

    @Test
    void authorListsOfficeMemory() throws Exception {
        seedOfficeMemory("fp-list-office", MemoryScope.OFFICE, null);

        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        String path = memoryPath(memberOffice.getId());
        HttpResponse<String> response = client.get("/api/v1" + path, token);
        assertThat(response.statusCode()).isEqualTo(200);
        OpenApiResponseValidator.assertValidGet(path, response);
        assertThat(response.body()).contains("fp-list-office");
    }

    @Test
    void listMemoryOtherOfficeReturnsForbidden() throws Exception {
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        HttpResponse<String> response = client.get("/api/v1" + memoryPath(otherOffice.getId()), token);
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("NO_MEMBERSHIP");
    }

    @Test
    void editorDeletesMemory() throws Exception {
        EditorialMemory memory = seedOfficeMemory("fp-delete-me", MemoryScope.OFFICE, null);
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        String path = memoryItemPath(memberOffice.getId(), memory.getId());
        HttpResponse<String> response = client.delete("/api/v1" + path, token);
        assertThat(response.statusCode()).isEqualTo(204);
        OpenApiResponseValidator.assertValidDelete(path, response);
        assertThat(dataManager.load(EditorialMemory.class).id(memory.getId()).optional()).isEmpty();
    }

    @Test
    void authorCannotDeleteMemory() throws Exception {
        EditorialMemory memory = seedOfficeMemory("fp-no-delete", MemoryScope.OFFICE, null);
        String token = client.obtainAccessToken(authorA.getUsername(), PASSWORD);
        HttpResponse<String> response = client.delete(
                "/api/v1" + memoryItemPath(memberOffice.getId(), memory.getId()), token);
        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(client.readProblem(response).path("code").asString()).isEqualTo("ROLE_REQUIRED");
    }

    @Test
    void deleteUnknownMemoryReturns404() throws Exception {
        String token = client.obtainAccessToken(editorUser.getUsername(), PASSWORD);
        HttpResponse<String> response = client.delete(
                "/api/v1" + memoryItemPath(memberOffice.getId(), UUID.randomUUID()), token);
        assertThat(response.statusCode()).isEqualTo(404);
        OpenApiResponseValidator.assertValidDelete(
                memoryItemPath(memberOffice.getId(), UUID.randomUUID()), response);
    }

    private EditorialMemory seedOfficeMemory(String fingerprint, MemoryScope scope, Finding sourceFinding) {
        Membership editorMembership = memberships.stream()
                .filter(m -> m.getUser().equals(editorUser))
                .findFirst()
                .orElseThrow();
        EditorialMemory memory = dataManager.create(EditorialMemory.class);
        memory.setOffice(memberOffice);
        memory.setFingerprint(fingerprint);
        memory.setCheckType(CheckType.STYLE);
        memory.setScope(scope);
        memory.setDecision(MemoryDecision.DO_NOT_SHOW);
        memory.setCreatedByMembership(editorMembership);
        memory.setSourceFinding(sourceFinding);
        return dataManager.save(memory);
    }

    private static String memoryPath(UUID officeId) {
        return "/offices/" + officeId + "/memory";
    }

    private static String memoryItemPath(UUID officeId, UUID memoryId) {
        return "/offices/" + officeId + "/memory/" + memoryId;
    }
}