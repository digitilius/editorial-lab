// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.entity.DictionaryKind;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component("editlab_StyleStampsCatalog")
public final class StyleStampsCatalog {

    private static final String RESOURCE = "checks/stamps/ru.txt";
    private static final int MAX_OFFICE_HINT_LINES = 150;
    private static final Locale LOCALE_RU = Locale.forLanguageTag("ru");

    private final List<String> platformStamps;

    public StyleStampsCatalog() {
        this.platformStamps = loadPlatformStamps();
    }

    /** One hint per line for {{stamps}}; empty string when no hints at all. */
    public String formatStampsVariable(OfficeRules rules, Logger log) {
        List<String> lines = new ArrayList<>(platformStamps);
        Set<String> seenLower = new LinkedHashSet<>();
        for (String stamp : platformStamps) {
            seenLower.add(stamp.toLowerCase(LOCALE_RU));
        }
        int officeLines = 0;
        for (DictionarySnapshot dict : rules.dictionaries()) {
            if (dict.kind() != DictionaryKind.STOPWORDS && dict.kind() != DictionaryKind.STYLEGUIDE) {
                continue;
            }
            for (DictionaryEntrySnapshot entry : dict.entries()) {
                officeLines += appendOfficeTerm(lines, seenLower, entry.term());
                if (entry.preferred() != null && !entry.preferred().isBlank()) {
                    officeLines += appendOfficeTerm(lines, seenLower, entry.preferred());
                }
                if (officeLines > MAX_OFFICE_HINT_LINES) {
                    if (log != null) {
                        log.warn(
                                "style.stamps: office stamp hints truncated to {} lines",
                                MAX_OFFICE_HINT_LINES);
                    }
                    while (lines.size() > platformStamps.size() + MAX_OFFICE_HINT_LINES) {
                        lines.removeLast();
                    }
                    return lines.isEmpty() ? "" : String.join("\n", lines);
                }
            }
        }
        return lines.isEmpty() ? "" : String.join("\n", lines);
    }

    /** Distinct lowercase needles for stampHints metric (platform + office). */
    public List<String> allHintNeedles(OfficeRules rules) {
        Set<String> needles = new LinkedHashSet<>();
        for (String stamp : platformStamps) {
            needles.add(stamp.toLowerCase(LOCALE_RU));
        }
        for (DictionarySnapshot dict : rules.dictionaries()) {
            if (dict.kind() != DictionaryKind.STOPWORDS && dict.kind() != DictionaryKind.STYLEGUIDE) {
                continue;
            }
            for (DictionaryEntrySnapshot entry : dict.entries()) {
                addNeedle(needles, entry.term());
                addNeedle(needles, entry.preferred());
            }
        }
        return List.copyOf(needles);
    }

    private static void addNeedle(Set<String> needles, String term) {
        if (term == null || term.isBlank()) {
            return;
        }
        needles.add(term.trim().toLowerCase(LOCALE_RU));
    }

    private static int appendOfficeTerm(List<String> lines, Set<String> seenLower, String term) {
        if (term == null || term.isBlank()) {
            return 0;
        }
        String trimmed = term.trim();
        String key = trimmed.toLowerCase(LOCALE_RU);
        if (seenLower.add(key)) {
            lines.add(trimmed);
            return 1;
        }
        return 0;
    }

    private static List<String> loadPlatformStamps() {
        ClassPathResource resource = new ClassPathResource(RESOURCE);
        if (!resource.exists()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        try (InputStream in = resource.getInputStream();
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                lines.add(trimmed);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load stamp hints from " + RESOURCE, e);
        }
        return List.copyOf(lines);
    }
}