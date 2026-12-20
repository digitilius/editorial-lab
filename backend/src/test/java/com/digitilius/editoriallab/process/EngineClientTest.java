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

import java.time.Duration;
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
    private static final String BASE_EXTERNAL = "http://engine.test/external-job-api";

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

    @Test
    void acquirePostsTopicLockDurationMaxJobsAndWorkerId() {
        RestClient.Builder processBuilder = RestClient.builder().baseUrl(BASE);
        MockRestServiceServer processServer = MockRestServiceServer.bindTo(processBuilder).build();
        RestClient.Builder externalBuilder = RestClient.builder().baseUrl(BASE_EXTERNAL);
        MockRestServiceServer externalServer = MockRestServiceServer.bindTo(externalBuilder).build();
        EngineClient dual = new EngineClient(processBuilder.build(), externalBuilder.build());

        externalServer.expect(requestTo(BASE_EXTERNAL + "/acquire/jobs"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.topic").value("checks.enqueue"))
                .andExpect(jsonPath("$.lockDuration").value("PT5M"))
                .andExpect(jsonPath("$.numberOfTasks").value(2))
                .andExpect(jsonPath("$.workerId").value("alpha-worker"))
                .andRespond(withSuccess("""
                        [{"id":"j-1","elementId":"extTask","processInstanceId":"pi-1","tenantId":"office-1",
                        "variables":[{"name":"runId","type":"string","value":"r-1"}]}]
                        """, MediaType.APPLICATION_JSON));

        var jobs = dual.acquire("checks.enqueue", Duration.ofMinutes(5), 2, "alpha-worker");

        assertThat(jobs).hasSize(1);
        assertThat(jobs.getFirst().id()).isEqualTo("j-1");
        assertThat(jobs.getFirst().variableMap()).containsEntry("runId", "r-1");
        externalServer.verify();
        processServer.verify();
    }

    @Test
    void acquireReturnsEmptyListWhenNoJobs() {
        RestClient.Builder processBuilder = RestClient.builder().baseUrl(BASE);
        MockRestServiceServer processServer = MockRestServiceServer.bindTo(processBuilder).build();
        RestClient.Builder externalBuilder = RestClient.builder().baseUrl(BASE_EXTERNAL);
        MockRestServiceServer externalServer = MockRestServiceServer.bindTo(externalBuilder).build();
        EngineClient dual = new EngineClient(processBuilder.build(), externalBuilder.build());

        externalServer.expect(requestTo(BASE_EXTERNAL + "/acquire/jobs"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(dual.acquire("checks.enqueue", Duration.ofMinutes(5), 1, "w")).isEmpty();
        externalServer.verify();
        processServer.verify();
    }

    @Test
    void completeAcquiredJobSendsWorkerIdAndVariables() {
        RestClient.Builder externalBuilder = RestClient.builder().baseUrl(BASE_EXTERNAL);
        MockRestServiceServer externalServer = MockRestServiceServer.bindTo(externalBuilder).build();
        EngineClient dual = new EngineClient(RestClient.builder().baseUrl(BASE).build(), externalBuilder.build());

        externalServer.expect(requestTo(BASE_EXTERNAL + "/acquire/jobs/j-1/complete"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.workerId").value("alpha-worker"))
                .andExpect(jsonPath("$.variables[0].name").value("status"))
                .andExpect(jsonPath("$.variables[0].value").value("done"))
                .andRespond(withSuccess());

        dual.complete("j-1", "alpha-worker", Map.of("status", "done"));
        externalServer.verify();
    }

    @Test
    void completeAcquiredJobWithEmptyVariablesOmitsOrEmptyVariables() {
        RestClient.Builder externalBuilder = RestClient.builder().baseUrl(BASE_EXTERNAL);
        MockRestServiceServer externalServer = MockRestServiceServer.bindTo(externalBuilder).build();
        EngineClient dual = new EngineClient(RestClient.builder().baseUrl(BASE).build(), externalBuilder.build());

        externalServer.expect(requestTo(BASE_EXTERNAL + "/acquire/jobs/j-1/complete"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.workerId").value("alpha-worker"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("variables"))))
                .andRespond(withSuccess());

        dual.complete("j-1", "alpha-worker", Map.of());
        externalServer.verify();
    }

    @Test
    void failAcquiredJobSendsErrorRetriesAndRetryTimeout() {
        RestClient.Builder externalBuilder = RestClient.builder().baseUrl(BASE_EXTERNAL);
        MockRestServiceServer externalServer = MockRestServiceServer.bindTo(externalBuilder).build();
        EngineClient dual = new EngineClient(RestClient.builder().baseUrl(BASE).build(), externalBuilder.build());

        externalServer.expect(requestTo(BASE_EXTERNAL + "/acquire/jobs/j-1/fail"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.workerId").value("fail-worker"))
                .andExpect(jsonPath("$.errorMessage").value("planned test failure"))
                .andExpect(jsonPath("$.retries").value(0))
                .andExpect(jsonPath("$.retryTimeout").value("PT1M"))
                .andRespond(withSuccess());

        dual.fail("j-1", "fail-worker", "planned test failure", 0, Duration.ofMinutes(1));
        externalServer.verify();
    }

    @Test
    void completeAcquiredJobNotFound() {
        RestClient.Builder externalBuilder = RestClient.builder().baseUrl(BASE_EXTERNAL);
        MockRestServiceServer externalServer = MockRestServiceServer.bindTo(externalBuilder).build();
        EngineClient dual = new EngineClient(RestClient.builder().baseUrl(BASE).build(), externalBuilder.build());

        externalServer.expect(requestTo(BASE_EXTERNAL + "/acquire/jobs/j-9/complete"))
                .andRespond(withResourceNotFound());

        assertThatThrownBy(() -> dual.complete("j-9", "w", Map.of()))
                .isInstanceOf(EngineNotFoundException.class);
    }

    @Test
    void completeAcquiredJobConflict() {
        RestClient.Builder externalBuilder = RestClient.builder().baseUrl(BASE_EXTERNAL);
        MockRestServiceServer externalServer = MockRestServiceServer.bindTo(externalBuilder).build();
        EngineClient dual = new EngineClient(RestClient.builder().baseUrl(BASE).build(), externalBuilder.build());

        externalServer.expect(requestTo(BASE_EXTERNAL + "/acquire/jobs/j-1/complete"))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        assertThatThrownBy(() -> dual.complete("j-1", "w", Map.of()))
                .isInstanceOf(EngineConflictException.class);
    }

    @Test
    void acquireUnavailableOnServerError() {
        RestClient.Builder externalBuilder = RestClient.builder().baseUrl(BASE_EXTERNAL);
        MockRestServiceServer externalServer = MockRestServiceServer.bindTo(externalBuilder).build();
        EngineClient dual = new EngineClient(RestClient.builder().baseUrl(BASE).build(), externalBuilder.build());

        externalServer.expect(requestTo(BASE_EXTERNAL + "/acquire/jobs"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> dual.acquire("checks.enqueue", Duration.ofMinutes(5), 1, "w"))
                .isInstanceOf(EngineUnavailableException.class);
    }

    @Test
    void correlateMessageDelivered() {
        server.expect(requestTo(BASE + "/runtime/process-instances?tenantId=office-1&businessKey=article-1&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"id":"pi-1","businessKey":"article-1","tenantId":"office-1","ended":false}],"total":1}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE
                        + "/runtime/executions?processInstanceId=pi-1&messageEventSubscriptionName=runsFinished&tenantId=office-1&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"id":"ex-1"}],"total":1}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/runtime/executions/ex-1"))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(jsonPath("$.action").value("messageEventReceived"))
                .andExpect(jsonPath("$.messageName").value("runsFinished"))
                .andExpect(jsonPath("$.variables[0].name").value("outcome"))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        assertThat(client.correlateMessage("office-1", "article-1", "runsFinished", Map.of("outcome", "ok")))
                .isEqualTo(MessageCorrelationResult.DELIVERED);
        server.verify();
    }

    @Test
    void correlateMessageNoProcessInstance() {
        server.expect(requestTo(BASE + "/runtime/process-instances?tenantId=office-1&businessKey=article-1&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[],"total":0}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.correlateMessage("office-1", "article-1", "runsFinished", Map.of()))
                .isEqualTo(MessageCorrelationResult.NO_PROCESS_INSTANCE);
        server.verify();
    }

    @Test
    void correlateMessageNoWaitingExecution() {
        server.expect(requestTo(BASE + "/runtime/process-instances?tenantId=office-1&businessKey=article-1&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"id":"pi-1","businessKey":"article-1","tenantId":"office-1","ended":false}],"total":1}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE
                        + "/runtime/executions?processInstanceId=pi-1&messageEventSubscriptionName=runsFinished&tenantId=office-1&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[],"total":0}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.correlateMessage("office-1", "article-1", "runsFinished", Map.of()))
                .isEqualTo(MessageCorrelationResult.NO_WAITING_EXECUTION);
        server.verify();
    }

    @Test
    void correlateMessageTriggerNotFoundReturnsNoWaiting() {
        server.expect(requestTo(BASE + "/runtime/process-instances?tenantId=office-1&businessKey=article-1&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"id":"pi-1","businessKey":"article-1","tenantId":"office-1","ended":false}],"total":1}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE
                        + "/runtime/executions?processInstanceId=pi-1&messageEventSubscriptionName=runsFinished&tenantId=office-1&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"id":"ex-1"}],"total":1}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/runtime/executions/ex-1"))
                .andRespond(withResourceNotFound());

        assertThat(client.correlateMessage("office-1", "article-1", "runsFinished", Map.of()))
                .isEqualTo(MessageCorrelationResult.NO_WAITING_EXECUTION);
        server.verify();
    }

    @Test
    void correlateMessageTriggerConflictReturnsNoWaiting() {
        server.expect(requestTo(BASE + "/runtime/process-instances?tenantId=office-1&businessKey=article-1&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"id":"pi-1","businessKey":"article-1","tenantId":"office-1","ended":false}],"total":1}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE
                        + "/runtime/executions?processInstanceId=pi-1&messageEventSubscriptionName=runsFinished&tenantId=office-1&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"id":"ex-1"}],"total":1}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/runtime/executions/ex-1"))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        assertThat(client.correlateMessage("office-1", "article-1", "runsFinished", Map.of()))
                .isEqualTo(MessageCorrelationResult.NO_WAITING_EXECUTION);
        server.verify();
    }

    @Test
    void finishedActivitiesPaged() {
        server.expect(requestTo(BASE + "/history/historic-activity-instances?processInstanceId=pi-1&finished=true&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"activityId":"a-1","activityType":"serviceTask","endTime":"2026-12-13T20:50:21.179Z"}],
                        "total":2}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/history/historic-activity-instances?processInstanceId=pi-1&finished=true&start=1&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"activityId":"endPublished","activityType":"endEvent",
                        "endTime":"2026-12-13T20:51:00.000Z"}],"total":2}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.finishedActivities("pi-1"))
                .extracting(EngineHistoricActivity::activityId)
                .containsExactly("a-1", "endPublished");
        server.verify();
    }

    @Test
    void historicVariablesBuildsMap() {
        server.expect(requestTo(BASE + "/history/historic-variable-instances?processInstanceId=pi-1&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"id":"hv-1","variable":{"name":"reviewDecision","type":"string","value":"publish"}},
                        {"id":"hv-2","variable":{"name":"articleId","type":"string","value":"article-1"}}],"total":2}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.historicVariables("pi-1"))
                .containsEntry("reviewDecision", "publish")
                .containsEntry("articleId", "article-1");
        server.verify();
    }

    @Test
    void endEventActivityIdFindsEndPublishedOrRejected() {
        server.expect(requestTo(BASE + "/history/historic-activity-instances?processInstanceId=pi-1&finished=true&start=0&size="
                        + EngineClient.PAGE_SIZE))
                .andRespond(withSuccess("""
                        {"data":[{"activityId":"tReview","activityType":"userTask","endTime":"2026-12-13T20:50:21.179Z"},
                        {"activityId":"endRejected","activityType":"endEvent","endTime":"2026-12-13T20:51:00.000Z"}],
                        "total":2}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.endEventActivityId("pi-1")).contains("endRejected");
        server.verify();
    }
}
