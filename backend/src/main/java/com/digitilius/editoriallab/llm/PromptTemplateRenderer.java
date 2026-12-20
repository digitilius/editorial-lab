// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PromptTemplateRenderer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_.-]+)\\s*\\}\\}");
    static final String PROMPT_VAR_MISSING = "promptVarMissing";

    private PromptTemplateRenderer() {}

    static String render(String template, Map<String, Object> vars) throws LlmException {
        Map<String, Object> safeVars = vars == null ? Map.of() : vars;
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            if (!safeVars.containsKey(name)) {
                throw new LlmException(PROMPT_VAR_MISSING, "Missing prompt variable: " + name);
            }
            Object value = safeVars.get(name);
            if (value == null) {
                throw new LlmException(PROMPT_VAR_MISSING, "Missing prompt variable: " + name);
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(String.valueOf(value)));
        }
        matcher.appendTail(out);
        String rendered = out.toString();
        if (rendered.contains("{{")) {
            throw new LlmException(PROMPT_VAR_MISSING, "Unresolved prompt placeholders remain");
        }
        return rendered;
    }

    static Map<String, Object> copyVars(Map<String, Object> vars) {
        return vars == null ? new HashMap<>() : new HashMap<>(vars);
    }
}