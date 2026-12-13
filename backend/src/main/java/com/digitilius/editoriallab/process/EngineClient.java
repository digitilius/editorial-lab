// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Thin client of the flowable-engine REST API ({@code /process-api}). It knows nothing about articles:
 * the caller passes tenant ids, business keys and string variables.
 *
 * <p>Errors: an unreachable engine or a 5xx becomes {@link EngineUnavailableException}, a 409 becomes
 * {@link EngineConflictException}, a 404 becomes {@link EngineNotFoundException}, any other rejected
 * request becomes {@link EngineException}. Lookups of a single object return an empty {@link Optional}
 * on 404 instead.
 */
public class EngineClient {

    /** Page size of list queries; the engine caps a page, so lists are read page by page. */
    static final int PAGE_SIZE = 500;

    private final RestClient restClient;

    public EngineClient(RestClient restClient) {
        this.restClient = restClient;
    }

    /** Deployments of a tenant with exactly this name. */
    public List<EngineDeployment> findDeployments(String tenantId, String name) {
        return readAll(new ParameterizedTypeReference<>() {
        }, "/repository/deployments", Map.of("tenantId", tenantId, "name", name));
    }

    /** Deploys one BPMN resource into a tenant under the given deployment name. */
    public EngineDeployment deploy(String tenantId, String deploymentName, String resourceName, byte[] content) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return resourceName;
            }
        });
        return call("deploy " + deploymentName, () -> restClient.post()
                .uri(builder -> builder.path("/repository/deployments")
                        .queryParam("tenantId", tenantId)
                        .queryParam("deploymentName", deploymentName)
                        .build())
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body)
                .retrieve()
                .body(EngineDeployment.class));
    }

    /** Starts the latest version of a process definition in a tenant. */
    public EngineProcessInstance startProcess(String processDefinitionKey,
                                              String businessKey,
                                              String tenantId,
                                              Map<String, String> variables) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("processDefinitionKey", processDefinitionKey);
        request.put("businessKey", businessKey);
        request.put("tenantId", tenantId);
        request.put("variables", toRestVariables(variables));
        return call("start " + processDefinitionKey, () -> restClient.post()
                .uri("/runtime/process-instances")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(EngineProcessInstance.class));
    }

    /** Running process instances of a tenant with this business key. */
    public List<EngineProcessInstance> findProcessInstances(String tenantId, String businessKey) {
        return readAll(new ParameterizedTypeReference<>() {
        }, "/runtime/process-instances", Map.of("tenantId", tenantId, "businessKey", businessKey));
    }

    /** A running process instance; empty when it has ended or never existed. */
    public Optional<EngineProcessInstance> getProcessInstance(String processInstanceId) {
        return find("process instance " + processInstanceId, () -> restClient.get()
                .uri("/runtime/process-instances/{id}", processInstanceId)
                .retrieve()
                .body(EngineProcessInstance.class));
    }

    /** A process instance from the history, running or finished; empty when it never existed. */
    public Optional<EngineHistoricProcessInstance> getHistoricProcessInstance(String processInstanceId) {
        return find("historic process instance " + processInstanceId, () -> restClient.get()
                .uri("/history/historic-process-instances/{id}", processInstanceId)
                .retrieve()
                .body(EngineHistoricProcessInstance.class));
    }

    /** Active tasks of a process instance. */
    public List<EngineTask> tasksOfProcessInstance(String processInstanceId) {
        return readAll(new ParameterizedTypeReference<>() {
        }, "/runtime/tasks", Map.of("processInstanceId", processInstanceId));
    }

    /** All active tasks of a tenant. */
    public List<EngineTask> tasksOfTenant(String tenantId) {
        return readAll(new ParameterizedTypeReference<>() {
        }, "/runtime/tasks", Map.of("tenantId", tenantId));
    }

    /** An active task; empty when it is completed or never existed. */
    public Optional<EngineTask> getTask(String taskId) {
        return find("task " + taskId, () -> restClient.get()
                .uri("/runtime/tasks/{id}", taskId)
                .retrieve()
                .body(EngineTask.class));
    }

    /** Candidate groups of an active task. */
    public List<String> candidateGroups(String taskId) {
        List<IdentityLink> links = call("identity links of task " + taskId, () -> restClient.get()
                .uri("/runtime/tasks/{id}/identitylinks", taskId)
                .retrieve()
                .body(new ParameterizedTypeReference<List<IdentityLink>>() {
                }));
        List<String> groups = new ArrayList<>();
        if (links != null) {
            for (IdentityLink link : links) {
                if ("candidate".equals(link.type()) && link.group() != null) {
                    groups.add(link.group());
                }
            }
        }
        return groups;
    }

    /**
     * Claims a task for an assignee. Claiming a task already held by the same assignee succeeds; a task
     * held by someone else gives {@link EngineConflictException}.
     */
    public void claim(String taskId, String assignee) {
        Map<String, Object> request = Map.of("action", "claim", "assignee", assignee);
        call("claim task " + taskId, () -> restClient.post()
                .uri("/runtime/tasks/{id}", taskId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .toBodilessEntity());
    }

    /** Completes a task, setting the given process variables. */
    public void complete(String taskId, Map<String, String> variables) {
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("action", "complete");
        if (!variables.isEmpty()) {
            request.put("variables", toRestVariables(variables));
        }
        call("complete task " + taskId, () -> restClient.post()
                .uri("/runtime/tasks/{id}", taskId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .toBodilessEntity());
    }

    private static List<Map<String, Object>> toRestVariables(Map<String, String> variables) {
        List<Map<String, Object>> result = new ArrayList<>();
        variables.forEach((name, value) -> result.add(Map.of("name", name, "type", "string", "value", value)));
        return result;
    }

    private <T> List<T> readAll(ParameterizedTypeReference<Page<T>> type, String path, Map<String, String> query) {
        List<T> result = new ArrayList<>();
        int start = 0;
        while (true) {
            int offset = start;
            Page<T> page = call("list " + path, () -> restClient.get()
                    .uri(builder -> {
                        builder.path(path);
                        query.forEach(builder::queryParam);
                        return builder.queryParam("start", offset).queryParam("size", PAGE_SIZE).build();
                    })
                    .retrieve()
                    .body(type));
            if (page == null || page.data() == null || page.data().isEmpty()) {
                return result;
            }
            result.addAll(page.data());
            start += page.data().size();
            if (start >= page.total()) {
                return result;
            }
        }
    }

    private <T> Optional<T> find(String what, Supplier<T> request) {
        try {
            return Optional.ofNullable(call(what, request));
        } catch (EngineNotFoundException e) {
            return Optional.empty();
        }
    }

    private <T> T call(String what, Supplier<T> request) {
        try {
            return request.get();
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                throw new EngineNotFoundException("Engine has no " + what, e);
            }
            if (e.getStatusCode().isSameCodeAs(HttpStatus.CONFLICT)) {
                throw new EngineConflictException("Engine conflict on " + what + ": " + e.getStatusText(), e);
            }
            throw new EngineException("Engine rejected " + what + " with HTTP " + e.getStatusCode().value(), e);
        } catch (HttpServerErrorException e) {
            throw new EngineUnavailableException("Engine failed on " + what + " with HTTP "
                    + e.getStatusCode().value(), e);
        } catch (ResourceAccessException e) {
            throw new EngineUnavailableException("Engine unreachable on " + what + ": " + e.getMessage(), e);
        } catch (RestClientResponseException e) {
            throw new EngineException("Engine answered " + what + " with HTTP " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new EngineException("Engine call " + what + " failed: " + e.getMessage(), e);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Page<T>(List<T> data, long total) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record IdentityLink(@Nullable String type, @Nullable String group, @Nullable String user) {
    }
}
