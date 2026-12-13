// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class ApiPathPrefixConfiguration implements WebMvcConfigurer {

    private static final String API_V1_PREFIX = "/api/v1";
    private static final String GENERATED_API_PACKAGE = "com.digitilius.editoriallab.api.generated.api";

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix(API_V1_PREFIX, ApiPathPrefixConfiguration::implementsGeneratedApi);
    }

    private static boolean implementsGeneratedApi(Class<?> handlerType) {
        if (!handlerType.isAnnotationPresent(RestController.class)) {
            return false;
        }
        for (Class<?> iface : handlerType.getInterfaces()) {
            if (GENERATED_API_PACKAGE.equals(iface.getPackageName())) {
                return true;
            }
        }
        return false;
    }
}