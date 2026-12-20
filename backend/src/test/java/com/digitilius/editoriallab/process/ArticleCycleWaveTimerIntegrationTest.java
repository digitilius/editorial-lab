// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Wave-1 timeout path: after submit the gateway advances via {@code stExpire1} when {@code runsFinished}
 * is not correlated.
 */
class ArticleCycleWaveTimerIntegrationTest extends AbstractEngineIntegrationTest {

    @DynamicPropertySource
    static void shortWaveTimeout(DynamicPropertyRegistry registry) {
        registry.add("editorial.engine.wave-timeout", () -> "PT2S");
    }

    @Test
    void waveTimerReachesReviewWithoutRunsFinished() {
        Article article = createArticle("Timer path");
        engineClient.complete(activeTask(article).id(), Map.of());
        completeWave1ViaExpire(article);

        assertThat(reload(article).getState()).isEqualTo(ArticleState.REVIEW);
        assertThat(requireActiveUserTask(article, ArticleCycleProcess.TASK_REVIEW).taskDefinitionKey())
                .isEqualTo(ArticleCycleProcess.TASK_REVIEW);
    }
}