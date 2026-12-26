// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation.llm;

import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.data.exception.UniqueConstraintViolationException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Idempotent startup seeder for platform translation prompts. */
@Component("editlab_PlatformTranslationPromptSeeder")
public class PlatformTranslationPromptSeeder {

    private static final Logger log = LoggerFactory.getLogger(PlatformTranslationPromptSeeder.class);

    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*\\}\\}");

    private static final String IDX_PLATFORM_PROMPT_CODE = "IDX_UNQ_EDITLAB_PROMPT_CODE_PLATFORM";
    private static final String IDX_PROMPT_VERSION_NUMBER = "IDX_UNQ_EDITLAB_PROMPT_VERSION_PROMPT_NUMBER";

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;

    public PlatformTranslationPromptSeeder(DataManager dataManager, SystemAuthenticator systemAuthenticator) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        systemAuthenticator.withSystem(() -> {
            ensureAll();
            return null;
        });
    }

    public void ensureAll() {
        for (PlatformTranslationPromptDefinition definition : PlatformTranslationPromptCatalog.ALL) {
            String text = loadAndValidateText(definition);
            Prompt prompt = findOrCreatePrompt(definition);
            ensureFirstVersion(prompt, text, definition.code());
        }
    }

    private String loadAndValidateText(PlatformTranslationPromptDefinition definition) {
        String text = loadClasspathUtf8(definition.resourcePath());
        assertTemplateMatchesCatalog(text, definition);
        return text;
    }

    static void assertTemplateMatchesCatalog(String text, PlatformTranslationPromptDefinition definition) {
        Set<String> found = new HashSet<>();
        Matcher matcher = PLACEHOLDER.matcher(text);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        if (!found.equals(definition.variableNames())) {
            throw new IllegalStateException(
                    "Prompt " + definition.resourcePath() + " placeholders " + found
                            + " do not match catalog " + definition.variableNames());
        }
        String withoutPlaceholders = PLACEHOLDER.matcher(text).replaceAll("");
        if (withoutPlaceholders.contains("{{")) {
            throw new IllegalStateException(
                    "Prompt " + definition.resourcePath() + " contains undeclared placeholder syntax");
        }
    }

    private Prompt findOrCreatePrompt(PlatformTranslationPromptDefinition definition) {
        Prompt existing = loadPlatformPrompt(definition.code());
        if (existing != null) {
            log.debug("Platform translation prompt {} already exists", definition.code());
            return existing;
        }
        Prompt created = dataManager.create(Prompt.class);
        created.setCode(definition.code());
        created.setPurpose(definition.purpose());
        created.setCheckType(null);
        created.setDescription(definition.description());
        created.setOffice(null);
        try {
            Prompt saved = dataManager.save(created);
            log.info("Created platform translation prompt {}", definition.code());
            return saved;
        } catch (RuntimeException e) {
            if (isUniqueViolation(e, IDX_PLATFORM_PROMPT_CODE)) {
                Prompt reloaded = loadPlatformPrompt(definition.code());
                if (reloaded == null) {
                    throw new IllegalStateException(
                            "Platform translation prompt " + definition.code() + " missing after unique constraint race",
                            e);
                }
                return reloaded;
            }
            throw e;
        }
    }

    private void ensureFirstVersion(Prompt prompt, String text, String code) {
        long versionCount = dataManager.loadValue(
                        "select count(pv) from editlab_PromptVersion pv where pv.prompt.id = :promptId",
                        Long.class)
                .parameter("promptId", prompt.getId())
                .one();
        if (versionCount > 0) {
            log.debug("Platform translation prompt {} already has versions; seeder will not add one", code);
            return;
        }
        PromptVersion version = dataManager.create(PromptVersion.class);
        version.setPrompt(prompt);
        version.setNumber(1);
        version.setText(text);
        version.setStatus(PromptStatus.APPROVED);
        version.setAuthor(null);
        version.setApprovedAt(OffsetDateTime.now());
        version.setModel(null);
        version.setParams(null);
        try {
            dataManager.save(version);
            log.info("Created approved v1 for platform translation prompt {}", code);
        } catch (RuntimeException e) {
            if (isUniqueViolation(e, IDX_PROMPT_VERSION_NUMBER)) {
                log.debug("Concurrent create of v1 for platform translation prompt {}; ignoring", code);
                return;
            }
            throw e;
        }
    }

    private Prompt loadPlatformPrompt(String code) {
        return dataManager.load(Prompt.class)
                .query("select p from editlab_Prompt p where p.code = :code and p.office is null")
                .parameter("code", code)
                .optional()
                .orElse(null);
    }

    static String loadClasspathUtf8(String resourcePath) {
        try (InputStream in = PlatformTranslationPromptSeeder.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException("Missing platform translation prompt resource: " + resourcePath);
            }
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
            if (text.isEmpty()) {
                throw new IllegalStateException("Blank platform translation prompt resource: " + resourcePath);
            }
            return text;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read platform translation prompt: " + resourcePath, e);
        }
    }

    private static boolean isUniqueViolation(RuntimeException exception, String constraintName) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof UniqueConstraintViolationException violation) {
                return constraintName.equals(violation.getConstraintName());
            }
            current = current.getCause();
        }
        return false;
    }
}