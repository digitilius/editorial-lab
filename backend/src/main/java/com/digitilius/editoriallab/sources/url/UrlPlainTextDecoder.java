// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.springframework.lang.Nullable;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decodes plain-text response bodies for URL sources.
 */
final class UrlPlainTextDecoder {

    private static final Pattern CHARSET = Pattern.compile("charset=\\s*\"?([A-Za-z0-9_.-]+)\"?", Pattern.CASE_INSENSITIVE);

    private UrlPlainTextDecoder() {
    }

    static String decode(byte[] body, @Nullable String contentTypeHeader) {
        Charset charset = charsetFromHeader(contentTypeHeader);
        CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        String text;
        try {
            text = decoder.decode(ByteBuffer.wrap(body)).toString();
        } catch (java.nio.charset.CharacterCodingException exception) {
            text = new String(body, charset);
        }
        if (text.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("binary content");
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    static Charset charsetFromHeader(@Nullable String contentTypeHeader) {
        if (contentTypeHeader == null) {
            return StandardCharsets.UTF_8;
        }
        Matcher matcher = CHARSET.matcher(contentTypeHeader);
        if (matcher.find()) {
            String name = matcher.group(1).trim();
            try {
                return Charset.forName(name);
            } catch (Exception ignored) {
                return StandardCharsets.UTF_8;
            }
        }
        return StandardCharsets.UTF_8;
    }

    static String mediaTypeBase(@Nullable String contentTypeHeader) {
        if (contentTypeHeader == null) {
            return "";
        }
        int semi = contentTypeHeader.indexOf(';');
        String base = semi >= 0 ? contentTypeHeader.substring(0, semi) : contentTypeHeader;
        return base.strip().toLowerCase(Locale.ROOT);
    }
}
