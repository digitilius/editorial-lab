// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.SecurityConfigurer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.DefaultSecurityFilterChain;
import tools.jackson.databind.ObjectMapper;

/**
 * Customizes the Jmix resource server filter chain so unauthenticated {@code /api/**} requests return
 * RFC 9457 problem details instead of a plain 401.
 */
@Configuration
public class ApiResourceServerSecurityConfiguration {

  private static final String RESOURCE_SERVER_CONFIGURER_QUALIFIER = "authorization-server-resource-server";

  @Bean
  @Qualifier(RESOURCE_SERVER_CONFIGURER_QUALIFIER)
  SecurityConfigurer<DefaultSecurityFilterChain, HttpSecurity> problemJsonAuthenticationConfigurer(
      ObjectMapper objectMapper) {
    return new ProblemJsonResourceServerConfigurer(objectMapper);
  }

}