// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.bpmn;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ensures the vendored BPMN editor tarball is present and matches the pinned digest (Track 7, step 7.1).
 */
class VendoredFlowableBpmnEditorTarballTest {

    private static final String EXPECTED_SHA256 =
            "8448f5550e0fe34582c3984d331a96a0157c086c95cdd37c4d2129c58ec36869";

    private static final String TARBALL = "digitilius-flowable-bpmn-editor-0.1.0.tgz";

    private static final String FILE_DEPENDENCY =
            "file:vendor/digitilius-flowable-bpmn-editor-0.1.0.tgz";

    @Test
    void vendoredTarballSha256MatchesPinnedDigest() throws IOException, NoSuchAlgorithmException {
        Path tarball = Path.of("vendor", TARBALL);
        assertThat(tarball).exists();

        byte[] bytes = Files.readAllBytes(tarball);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        String actual = HexFormat.of().formatHex(digest.digest(bytes));
        assertThat(actual).isEqualTo(EXPECTED_SHA256);
    }

    @Test
    void packageJsonReferencesVendoredTarball() throws IOException {
        String packageJson = Files.readString(Path.of("package.json"), StandardCharsets.UTF_8);
        assertThat(packageJson).contains(FILE_DEPENDENCY);
    }
}
