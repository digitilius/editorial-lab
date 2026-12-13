// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Request shapes and error mapping of {@link EngineClient} against a stubbed engine.
 */
class EngineClientTest {

    private static final String BASE = "http://engine.test/process-api";

    MockRestServiceServer server;
    EngineClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(BASE)
                .defaultHeaders(headers -> headers.setBasicAuth("app", "secret"));
        server = MockRestServiceServer.bindTo(builder).build();
        client = new EngineClient(builder.build());
    }

    @Test
    void startSendsBusinessKeyTenantAndStringVariablesWithBasicAuth() {
        server.expect(requestTo(BASE + "/runtime/process-instances"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Basic YXBwOnNlY3JldA=="))
                .andExpect(jsonPath("$.processDefinitionKey").value("mvpArticleCycle"))
                .andExpect(jsonPath("$.businessKey").value("article-1"))
                .andExpect(jsonPath("$.tenantId").value("office-1"))
                .andExpect(jsonPath("$.variables[0].name").value("articleId"))
                .andExpect(jsonPath("$.variables[0].type").value("string"))
                .andExpect(jsonPath("$.variables[0].value").value("article-1"))
                .andRespond(withSuccess("""
                        {"id":"pi-1","businessKey":"article-1","tenantId":"office-1","ended":false,"extra":1}
                        """, MediaType.APPLICATION_JSON));

        EngineProcessInstance instance = client.startProcess("mvpArticleCycle", "article-1", "office-1",
                Map.of("articleId", "article-1"));

        assertThat(instance.id()).isEqualTo("pi-1");
        assertThat(instance.ended()).isFalse();
        server.verify();
    }

    @Test
    void deployPostsMultipartWithTenantAndNameInQuery() {
        server.expect(requestTo(BASE + "/repository/deployments?tenantId=office-1&deploymentName=first-slice-abc"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Content-Type", org.hamcrest.Matchers.startsWith("multipart/form-data")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("filename=\"first-slice.bpmn\"")))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"id\":\"d-1\",\"name\":\"first-slice-abc\",\"tenantId\":\"office-1\"}"));

        EngineDeployment deployment = client.deploy("office-1", "first-slice-abc", "first-slice.bpmn", "<bpmn/>".getBytes());

        assertThat(deployment.id()).isEqualTo("d-1");
        server.verify();
    }

    @Test
    void listsAreReadPageByPage() {
        server.expect(requestTo(BASE + "/runtime/tasks?tenantId=office-1&start=0&size=" + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"id":"t-1","taskDefinitionKey":"tDraft","processInstanceId":"pi-1",
                        "createTime":"2026-12-13T20:50:21.179Z"}],"total":2}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/runtime/tasks?tenantId=office-1&start=1&size=" + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"id":"t-2","taskDefinitionKey":"tReview","processInstanceId":"pi-2"}],"total":2}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.tasksOfTenant("office-1")).extracting(EngineTask::id).containsExactly("t-1", "t-2");
        server.verify();
    }

    @Test
    void missingTaskIsEmpty() {
        server.expect(requestTo(BASE + "/runtime/tasks/t-9")).andRespond(withResourceNotFound());

        assertThat(client.getTask("t-9")).isEmpty();
    }

    @Test
    void claimOfTaskHeldBySomeoneElseIsConflict() {
        server.expect(requestTo(BASE + "/runtime/tasks/t-1"))
                .andExpect(jsonPath("$.action").value("claim"))
                .andExpect(jsonPath("$.assignee").value("m-2"))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        assertThatThrownBy(() -> client.claim("t-1", "m-2")).isInstanceOf(EngineConflictException.class);
    }

    @Test
    void completeOfMissingTaskIsNotFound() {
        server.expect(requestTo(BASE + "/runtime/tasks/t-1"))
                .andExpect(jsonPath("$.action").value("complete"))
                .andExpect(jsonPath("$.variables[0].name").value("reviewDecision"))
                .andRespond(withResourceNotFound());

        assertThatThrownBy(() -> client.complete("t-1", Map.of("reviewDecision", "return")))
                .isInstanceOf(EngineNotFoundException.class);
    }

    @Test
    void serverErrorAndWrongCredentialsAreDistinguished() {
        server.expect(requestTo(BASE + "/runtime/tasks/t-1")).andRespond(withServerError());
        server.expect(requestTo(BASE + "/runtime/tasks/t-1")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> client.getTask("t-1")).isInstanceOf(EngineUnavailableException.class);
        assertThatThrownBy(() -> client.getTask("t-1"))
                .isInstanceOf(EngineException.class)
                .isNotInstanceOf(EngineUnavailableException.class);
    }

    @Test
    void unreachableEngineIsUnavailable() {
        EngineClient unreachable = new EngineClient(RestClient.builder().baseUrl("http://127.0.0.1:1/process-api").build());

        assertThatThrownBy(() -> unreachable.findProcessInstances("office-1", "article-1"))
                .isInstanceOf(EngineUnavailableException.class);
    }
}
