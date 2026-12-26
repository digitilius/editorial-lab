// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.glossary;

import com.digitilius.editoriallab.entity.DictionaryKind;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;

public final class GlossaryFingerprint {

    static final String DESCRIPTOR_PREFIX = "glossary.dictionary|";
    static final String PENDING_PREFIX = "glossary.pending|";
    private static final int MAX_LENGTH = 255;

    private GlossaryFingerprint() {}

    public static String buildPending(UUID entryId, String matchedSpan) {
        String normalized = normalizeQuote(matchedSpan);
        String body = PENDING_PREFIX + entryId + "|" + normalized;
        if (body.length() <= MAX_LENGTH) {
            return body;
        }
        return PENDING_PREFIX + entryId + "|sha256:" + sha256Hex(entryId + "|" + normalized);
    }

    public static String build(DictionaryKind kind, String entryTerm, String matchedSpan) {
        String normalized = normalizeQuote(matchedSpan);
        String body = DESCRIPTOR_PREFIX + kind.getId() + "|" + entryTerm + "|" + normalized;
        if (body.length() <= MAX_LENGTH) {
            return body;
        }
        String rest = kind.getId() + "|" + entryTerm + "|" + normalized;
        return DESCRIPTOR_PREFIX + kind.getId() + "|sha256:" + sha256Hex(rest);
    }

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