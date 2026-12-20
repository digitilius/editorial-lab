// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;

import java.time.Duration;
import java.util.UUID;

/**
 * The published flowable-engine image with its own PostgreSQL, started once per test JVM and shared by
 * all engine integration tests. Ports are mapped to random free host ports; the containers are removed
 * when the JVM exits. Credentials are generated per run.
 */
public final class EngineContainers {

    public static final String ENGINE_IMAGE = "ghcr.io/digitilius/flowable-engine:0.2.0";
    public static final String APP_USER = "app";
    public static final String APP_PASSWORD = "app-" + UUID.randomUUID();
    public static final String WEBHOOK_SECRET = "webhook-" + UUID.randomUUID();

    private static final String ADMIN_PASSWORD = "admin-" + UUID.randomUUID();
    private static final String DB_PASSWORD = "db-" + UUID.randomUUID();

    private static GenericContainer<?> engine;
    private static EngineWebhookRelay webhookRelay;

    private EngineContainers() {
    }

    /** Starts the engine if needed and points {@code editorial.engine.*} at it. */
    public static void register(DynamicPropertyRegistry registry) {
        GenericContainer<?> started = start();
        registry.add("editorial.engine.enabled", () -> "true");
        registry.add("editorial.engine.url", () -> "http://" + started.getHost() + ":" + started.getMappedPort(8080));
        registry.add("editorial.engine.username", () -> APP_USER);
        registry.add("editorial.engine.password", () -> APP_PASSWORD);
        registry.add("editorial.engine.webhook-secret", () -> WEBHOOK_SECRET);
        // Tests run the reconciliation explicitly, so a background run does not race with assertions.
        registry.add("editorial.engine.polling-enabled", () -> "false");
    }

    public static EngineWebhookRelay webhookRelay() {
        start();
        return webhookRelay;
    }

    public static void setWebhookTarget(int appPort) {
        webhookRelay().setTarget(appPort);
    }

    public static void clearWebhookTarget() {
        if (webhookRelay != null) {
            webhookRelay.clearTarget();
        }
    }

    public static synchronized GenericContainer<?> start() {
        if (engine != null) {
            return engine;
        }
        try {
            webhookRelay = EngineWebhookRelay.start();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to start webhook relay", e);
        }
        int relayPort = webhookRelay.port();
        org.testcontainers.Testcontainers.exposeHostPorts(relayPort);

        Network network = Network.newNetwork();
        GenericContainer<?> database = new GenericContainer<>("postgres:17")
                .withNetwork(network)
                .withNetworkAliases("engine-db")
                .withEnv("POSTGRES_DB", "flowable")
                .withEnv("POSTGRES_USER", "flowable")
                .withEnv("POSTGRES_PASSWORD", DB_PASSWORD)
                .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\s", 2)
                        .withStartupTimeout(Duration.ofMinutes(2)));
        database.start();
        String webhookUrl = "http://host.testcontainers.internal:" + relayPort + "/engine/webhooks";
        GenericContainer<?> container = new GenericContainer<>(ENGINE_IMAGE)
                .withNetwork(network)
                .withExposedPorts(8080)
                .withEnv("ENGINE_DB_URL", "jdbc:postgresql://engine-db:5432/flowable")
                .withEnv("ENGINE_DB_USER", "flowable")
                .withEnv("ENGINE_DB_PASSWORD", DB_PASSWORD)
                .withEnv("ENGINE_APP_USER", APP_USER)
                .withEnv("ENGINE_APP_PASSWORD", APP_PASSWORD)
                .withEnv("ENGINE_ADMIN_USER", "admin")
                .withEnv("ENGINE_ADMIN_PASSWORD", ADMIN_PASSWORD)
                .withEnv("ENGINE_WEBHOOK_URL", webhookUrl)
                .withEnv("ENGINE_WEBHOOK_SECRET", WEBHOOK_SECRET)
                .waitingFor(Wait.forHttp("/actuator/health").forPort(8080).forStatusCode(200)
                        .withStartupTimeout(Duration.ofMinutes(3)));
        container.start();
        engine = container;
        return engine;
    }
}
