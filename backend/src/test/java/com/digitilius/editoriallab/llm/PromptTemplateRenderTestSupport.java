// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.llm;

import java.util.Map;

/** Same-package access to package-private {@link PromptTemplateRenderer} for integration tests. */
public final class PromptTemplateRenderTestSupport {

    private PromptTemplateRenderTestSupport() {}

    public static String render(String template, Map<String, Object> vars) throws LlmException {
        return PromptTemplateRenderer.render(template, vars);
    }
}