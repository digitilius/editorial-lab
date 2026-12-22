// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Decodes plain-text source bytes ({@code .txt} / {@code .md}) for the writer API. Tries strict UTF-8 first;
 * falls back to Windows-1251 when UTF-8 is not valid (legacy Russian exports). Document text is not logged.
 */
public final class SourceTextCharsetDecoder {

    private static final Charset WINDOWS_1251 = Charset.forName("windows-1251");

    private SourceTextCharsetDecoder() {
    }

    /**
     * Decodes bytes to a Java string and normalizes line endings to LF.
     *
     * @throws IllegalArgumentException when the bytes contain ASCII NUL (treated as binary)
     */
    public static String decode(byte[] content) {
        if (content.length == 0) {
            return "";
        }
        String text = decodeWithoutLineEndingNormalization(content);
        if (text.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Unsupported file type");
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static String decodeWithoutLineEndingNormalization(byte[] content) {
        BomEncoding bom = detectBom(content);
        if (bom != null) {
            return bom.charset().decode(ByteBuffer.wrap(content, bom.skip(), content.length - bom.skip()))
                    .toString();
        }
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            CharBuffer decoded = decoder.decode(ByteBuffer.wrap(content));
            return decoded.toString();
        } catch (CharacterCodingException utf8Failure) {
            return WINDOWS_1251.decode(ByteBuffer.wrap(content)).toString();
        }
    }

    private static BomEncoding detectBom(byte[] content) {
        if (content.length >= 3
                && content[0] == (byte) 0xEF
                && content[1] == (byte) 0xBB
                && content[2] == (byte) 0xBF) {
            return new BomEncoding(StandardCharsets.UTF_8, 3);
        }
        if (content.length >= 2 && content[0] == (byte) 0xFF && content[1] == (byte) 0xFE) {
            return new BomEncoding(StandardCharsets.UTF_16LE, 2);
        }
        if (content.length >= 2 && content[0] == (byte) 0xFE && content[1] == (byte) 0xFF) {
            return new BomEncoding(StandardCharsets.UTF_16BE, 2);
        }
        return null;
    }

    private record BomEncoding(Charset charset, int skip) {}
}