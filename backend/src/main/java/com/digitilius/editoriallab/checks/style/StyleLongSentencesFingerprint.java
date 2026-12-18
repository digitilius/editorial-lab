// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

public final class StyleLongSentencesFingerprint {

    static final String DESCRIPTOR_PREFIX = "style.long-sentences|";
    private static final int MAX_LENGTH = 255;

    private StyleLongSentencesFingerprint() {}

    public static String build(String ruleId, String normalizedKey) {
        String normalized = normalizeKey(normalizedKey);
        String body = DESCRIPTOR_PREFIX + ruleId + "|" + normalized;
        if (body.length() <= MAX_LENGTH) {
            return body;
        }
        return DESCRIPTOR_PREFIX + ruleId + "|sha256:" + sha256Hex(normalized);
    }

    static String normalizeKey(String key) {
        if (key == null || key.isEmpty()) {
            return "";
        }
        String lower = key.toLowerCase(Locale.ROOT).replace('ё', 'е');
        StringBuilder sb = new StringBuilder(lower.length());
        boolean lastSpace = false;
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            if (Character.isWhitespace(ch)) {
                if (!lastSpace) {
                    sb.append(' ');
                    lastSpace = true;
                }
            } else {
                sb.append(ch);
                lastSpace = false;
            }
        }
        int start = 0;
        int end = sb.length();
        while (start < end && sb.charAt(start) == ' ') {
            start++;
        }
        while (end > start && sb.charAt(end - 1) == ' ') {
            end--;
        }
        return sb.substring(start, end);
    }

    private static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}