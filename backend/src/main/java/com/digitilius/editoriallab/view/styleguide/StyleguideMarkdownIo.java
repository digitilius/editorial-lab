// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.styleguide;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

public final class StyleguideMarkdownIo {

    private static final Pattern UNSAFE_FILE_CHARS = Pattern.compile("[^\\p{L}\\p{N}._-]+");
    private static final String DEFAULT_EXPORT_BASENAME = "styleguide";

    private StyleguideMarkdownIo() {}

    public static String readUtf8(InputStream inputStream) throws IOException {
        byte[] bytes = inputStream.readAllBytes();
        if (bytes.length >= 3 && bytes[0] == (byte) 0xEF && bytes[1] == (byte) 0xBB && bytes[2] == (byte) 0xBF) {
            bytes = java.util.Arrays.copyOfRange(bytes, 3, bytes.length);
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static String baseNameWithoutExtension(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return "";
        }
        String trimmed = fileName.trim();
        int slash = Math.max(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'));
        if (slash >= 0 && slash + 1 < trimmed.length()) {
            trimmed = trimmed.substring(slash + 1);
        }
        int dot = trimmed.lastIndexOf('.');
        if (dot > 0) {
            return trimmed.substring(0, dot);
        }
        return trimmed;
    }

    public static String sanitizeExportFileName(String name) {
        if (name == null || name.isBlank()) {
            return DEFAULT_EXPORT_BASENAME;
        }
        String sanitized = UNSAFE_FILE_CHARS.matcher(name.trim()).replaceAll("_");
        if (sanitized.isBlank() || ".".equals(sanitized) || "..".equals(sanitized)) {
            return DEFAULT_EXPORT_BASENAME;
        }
        return sanitized;
    }
}