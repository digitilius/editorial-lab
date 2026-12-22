// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceTextCharsetDecoderTest {

    @Test
    void decodesUtf8() {
        byte[] bytes = "plain text".getBytes(StandardCharsets.UTF_8);
        assertThat(SourceTextCharsetDecoder.decode(bytes)).isEqualTo("plain text");
    }

    @Test
    void decodesUtf8WithBom() {
        byte[] bytes = new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'h', 'i'};
        assertThat(SourceTextCharsetDecoder.decode(bytes)).isEqualTo("hi");
    }

    @Test
    void decodesUtf16LeWithBom() {
        byte[] bytes = new byte[] {(byte) 0xFF, (byte) 0xFE, 'a', 0, 'b', 0};
        assertThat(SourceTextCharsetDecoder.decode(bytes)).isEqualTo("ab");
    }

    @Test
    void decodesWindows1251Cyrillic() {
        Charset charset = Charset.forName("windows-1251");
        byte[] bytes = "Привет".getBytes(charset);
        assertThat(SourceTextCharsetDecoder.decode(bytes)).isEqualTo("Привет");
    }

    @Test
    void normalizesCrlfToLf() {
        byte[] bytes = "a\r\nb\r\nc".getBytes(StandardCharsets.UTF_8);
        assertThat(SourceTextCharsetDecoder.decode(bytes)).isEqualTo("a\nb\nc");
    }

    @Test
    void rejectsNulBytesAsBinary() {
        byte[] bytes = new byte[] {'o', 'k', 0, 'x'};
        assertThatThrownBy(() -> SourceTextCharsetDecoder.decode(bytes))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unsupported file type");
    }
}