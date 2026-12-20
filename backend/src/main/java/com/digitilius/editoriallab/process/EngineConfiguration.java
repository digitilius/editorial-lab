// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import com.digitilius.editoriallab.process.worker.EngineWorkerProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

/**
 * Registers the engine settings and the REST client of flowable-engine, and enables the polling job.
 */
@Configuration
@EnableConfigurationProperties({EngineProperties.class, EngineWorkerProperties.class})
@EnableScheduling
public class EngineConfiguration {

    @Bean
    EngineClient engineClient(EngineProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.getConnectTimeout());
        requestFactory.setReadTimeout(properties.getReadTimeout());
        String root = properties.getUrl().replaceAll("/+$", "");
        RestClient processApi = RestClient.builder()
                .baseUrl(root + "/process-api")
                .requestFactory(requestFactory)
                .defaultHeaders(headers -> headers.setBasicAuth(properties.getUsername(), properties.getPassword()))
                .build();
        RestClient externalJobApi = RestClient.builder()
                .baseUrl(root + "/external-job-api")
                .requestFactory(requestFactory)
                .defaultHeaders(headers -> headers.setBasicAuth(properties.getUsername(), properties.getPassword()))
                .build();
        return new EngineClient(processApi, externalJobApi);
    }
}
