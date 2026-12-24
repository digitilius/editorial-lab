// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.styleguide;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class StyleguideMarkdownIoTest {

    @Test
    void stripsUtf8BomAndReadsContent() throws Exception {
        byte[] withBom = new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'h', 'i'};
        String text = StyleguideMarkdownIo.readUtf8(new ByteArrayInputStream(withBom));
        assertThat(text).isEqualTo("hi");
    }

    @Test
    void baseNameWithoutExtensionStripsPathAndSuffix() {
        assertThat(StyleguideMarkdownIo.baseNameWithoutExtension("/tmp/rules.md")).isEqualTo("rules");
        assertThat(StyleguideMarkdownIo.baseNameWithoutExtension("notes.markdown")).isEqualTo("notes");
    }

    @Test
    void sanitizeExportFileNameReplacesUnsafeCharacters() {
        assertThat(StyleguideMarkdownIo.sanitizeExportFileName("My Guide / v1")).isEqualTo("My_Guide_v1");
        assertThat(StyleguideMarkdownIo.sanitizeExportFileName("   ")).isEqualTo("styleguide");
    }
}