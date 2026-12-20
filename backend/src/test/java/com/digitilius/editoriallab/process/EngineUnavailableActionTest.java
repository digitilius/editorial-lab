// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.test_support.OpenApiResponseValidator;
import com.digitilius.editoriallab.test_support.PkceTestClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

/**
 * A panel action while the engine is unavailable answers 503 with the contract's Problem body.
 */
class EngineUnavailableActionTest extends AbstractEngineIntegrationTest {

    @Autowired
    ObjectMapper objectMapper;

    @MockitoSpyBean
    EngineClient engineClientSpy;

    PkceTestClient client;

    @BeforeEach
    void setUpClient() {
        client = new PkceTestClient(port, objectMapper);
    }

    @AfterEach
    void resetSpy() {
        Mockito.reset(engineClientSpy);
    }

    @Test
    void actionAnswers503WhenEngineIsUnavailable() throws Exception {
        Article article = createArticle("Engine unavailable");
        String authorToken = client.obtainAccessToken(author.getUsername(), PASSWORD);
        doThrow(new EngineUnavailableException("engine down", null)).when(engineClientSpy).getTask(anyString());

        HttpResponse<String> response = client.postJson(actionPath(article), authorToken, "{}");

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Content-Type"))
                .hasValueSatisfying(value -> assertThat(value).contains("application/problem+json"));
        assertThat(client.readProblem(response).get("code").asString()).isEqualTo("ENGINE_UNAVAILABLE");
        OpenApiResponseValidator.assertValidPost(actionPath(article).substring("/api/v1".length()), response);
        assertThat(reload(article).getState()).isEqualTo(ArticleState.DRAFT);
        assertThat(activeTask(article).taskDefinitionKey()).isEqualTo(ArticleCycleProcess.TASK_DRAFT);
    }

    private static String actionPath(Article article) {
        return "/api/v1/articles/" + article.getId() + "/actions/submit";
    }
}
