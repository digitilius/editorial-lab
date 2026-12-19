// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration
@Profile("prod")
class ProdDeploymentConfiguration {

    @Bean
    static BeanFactoryPostProcessor prodDeploymentRequirementsValidator(Environment environment) {
        return beanFactory -> ProdDeploymentRequirements.validate(environment);
    }
}