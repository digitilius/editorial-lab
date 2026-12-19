// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security.oauth2;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.SecurityConfigurer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.token.DelegatingOAuth2TokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2AccessTokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;
import org.springframework.security.web.DefaultSecurityFilterChain;

/**
 * Customizes the Jmix Authorization Server for the public SPA client.
 * <p>
 * Stock Spring Authorization Server does not issue refresh tokens to public clients and does not
 * authenticate public clients on the refresh and revocation endpoints. Both capabilities are required
 * by the SPA flow, so they are added here without changing the stock PKCE code exchange.
 */
@Configuration
public class AuthorizationServerConfiguration {

    /**
     * Qualifier of the Jmix authorization server filter chain. The matching configurer bean is applied
     * to that chain by {@code AuthServerAutoConfiguration}.
     */
    private static final String AUTHORIZATION_SERVER_CONFIGURER_QUALIFIER = "authorization-server";

    /**
     * Reference tokens are introspected through the authorization store, so only the access and refresh
     * token generators are needed. The refresh generator also serves public clients.
     */
    @Bean
    OAuth2TokenGenerator<? extends OAuth2Token> oAuth2TokenGenerator() {
        return new DelegatingOAuth2TokenGenerator(
                new OAuth2AccessTokenGenerator(),
                new PublicClientRefreshTokenGenerator());
    }

    @Bean
    @Qualifier(AUTHORIZATION_SERVER_CONFIGURER_QUALIFIER)
    SecurityConfigurer<DefaultSecurityFilterChain, HttpSecurity> publicClientGrantSecurityConfigurer(
            RegisteredClientRepository registeredClientRepository) {
        return new PublicClientGrantSecurityConfigurer(registeredClientRepository);
    }

    /**
     * Wraps the Jmix authorization store with refresh token reuse detection. A bean post processor is
     * used because the Jmix add-on creates its OAuth2AuthorizationService bean itself.
     */
    @Bean
    static BeanPostProcessor refreshTokenReuseDetectionPostProcessor(JdbcOperations jdbcOperations,
                                                                     PlatformTransactionManager transactionManager) {
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof OAuth2AuthorizationService authorizationService
                        && !(bean instanceof RefreshTokenReuseDetectingAuthorizationService)) {
                    return new RefreshTokenReuseDetectingAuthorizationService(
                            authorizationService, jdbcOperations, transactionTemplate);
                }
                return bean;
            }
        };
    }
}
