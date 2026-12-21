// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.llm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;

public final class LlmFingerprint {

    static final int MAX_LENGTH = 255;

    private LlmFingerprint() {}

    public static String build(String blockDescriptorId, String kind, String quoteText) {
        String normalized = normalizeQuote(quoteText);
        String body = blockDescriptorId + "|" + kind + "|" + normalized;
        if (body.length() <= MAX_LENGTH) {
            return body;
        }
        String hashInput = kind + "|" + normalized;
        return blockDescriptorId + "|" + kind + "|sha256:" + sha256Hex(hashInput);
    }

    /**
     * Same normalization rules as {@link com.digitilius.editoriallab.checks.typography.TypographyFingerprint}
     * and {@link com.digitilius.editoriallab.checks.glossary.GlossaryFingerprint} (package-private there).
     */
    static String normalizeQuote(String span) {
        if (span == null || span.isEmpty()) {
            return "";
        }
        String nfc = Normalizer.normalize(span, Normalizer.Form.NFC);
        StringBuilder sb = new StringBuilder(nfc.length());
        boolean lastWasSpace = false;
        for (int i = 0; i < nfc.length(); i++) {
            char ch = nfc.charAt(i);
            char folded = foldChar(ch);
            if (folded == ' ') {
                if (!lastWasSpace) {
                    sb.append(' ');
                    lastWasSpace = true;
                }
            } else {
                sb.append(folded);
                lastWasSpace = false;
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

    private static char foldChar(char ch) {
        return switch (ch) {
            case '\u00A0', '\u202F' -> ' ';
            case '\u00AB', '\u00BB', '\u201E', '\u201C', '\u201D', '\u2018', '\u2019' -> '"';
            case '\u2014', '\u2013' -> '-';
            default -> ch;
        };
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