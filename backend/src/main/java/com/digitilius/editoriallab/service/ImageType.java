// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * Accepted image formats, detected by the file signature (magic bytes), never by the declared content type
 * or the file name. SVG is not accepted: it can carry scripts.
 */
public enum ImageType {
    PNG("png", "image/png"),
    JPEG("jpg", "image/jpeg"),
    GIF("gif", "image/gif"),
    WEBP("webp", "image/webp");

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    private final String extension;
    private final String contentType;

    ImageType(String extension, String contentType) {
        this.extension = extension;
        this.contentType = contentType;
    }

    public String extension() {
        return extension;
    }

    public String contentType() {
        return contentType;
    }

    public static Optional<ImageType> detect(byte[] content) {
        if (startsWith(content, PNG_SIGNATURE)) {
            return Optional.of(PNG);
        }
        if (content.length >= 3 && (content[0] & 0xFF) == 0xFF && (content[1] & 0xFF) == 0xD8
                && (content[2] & 0xFF) == 0xFF) {
            return Optional.of(JPEG);
        }
        if (startsWith(content, "GIF87a".getBytes()) || startsWith(content, "GIF89a".getBytes())) {
            return Optional.of(GIF);
        }
        if (content.length >= 12 && startsWith(content, "RIFF".getBytes())
                && Arrays.equals(content, 8, 12, "WEBP".getBytes(), 0, 4)) {
            return Optional.of(WEBP);
        }
        return Optional.empty();
    }

    /** The type of a stored file by its extension; the file was checked by {@link #detect} on upload. */
    public static Optional<ImageType> fromFileName(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        for (ImageType type : values()) {
            if (lower.endsWith("." + type.extension)) {
                return Optional.of(type);
            }
        }
        return lower.endsWith(".jpeg") ? Optional.of(JPEG) : Optional.empty();
    }

    private static boolean startsWith(byte[] content, byte[] prefix) {
        return content.length >= prefix.length && Arrays.equals(content, 0, prefix.length, prefix, 0, prefix.length);
    }
}
