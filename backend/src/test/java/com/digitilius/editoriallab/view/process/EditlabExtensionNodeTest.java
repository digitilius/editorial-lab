// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.process;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Runs Node unit tests for the editlab BPMN extension (pure TS under {@code src/test/editlab-extension}).
 */
class EditlabExtensionNodeTest {

    private static final long TIMEOUT_SECONDS = 120;

    @Test
    void editlabExtensionNodeTestsPass() throws Exception {
        Path backendDir = Path.of("").toAbsolutePath().normalize();
        Path node = findNodeExecutable().orElseThrow(() -> new IllegalStateException(
                "Node.js executable not found on PATH, in /usr/local/bin, /usr/bin or under ~/.vaadin/node-v*/bin/node. "
                        + "Install Node or run Vaadin frontend build once to download it."));

        List<String> command = new ArrayList<>();
        command.add(node.toString());
        command.add("--import");
        command.add("./src/test/editlab-extension/register-loader.mjs");
        command.add("--experimental-strip-types");
        command.add("--test");
        command.add("src/test/editlab-extension/*.test.ts");

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(backendDir.toFile());
        builder.redirectErrorStream(true);

        Process process = builder.start();
        String output = readAll(process.getInputStream());
        boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            fail("Editlab extension Node tests timed out after " + TIMEOUT_SECONDS + "s\n" + output);
        }

        assertThat(process.exitValue())
                .as("editlab extension node tests\n%s", output)
                .isZero();
    }

    private static Optional<Path> findNodeExecutable() throws IOException {
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null && !pathEnv.isBlank()) {
            for (String dir : pathEnv.split(FileSystems.getDefault().getSeparator())) {
                Path candidate = Path.of(dir, "node");
                if (Files.isExecutable(candidate)) {
                    return Optional.of(candidate);
                }
            }
        }

        // The Gradle test worker may run with a PATH that lacks the Node.js install directories.
        for (String fallback : List.of("/usr/local/bin/node", "/usr/bin/node")) {
            Path candidate = Path.of(fallback);
            if (Files.isExecutable(candidate)) {
                return Optional.of(candidate);
            }
        }

        Path home = Path.of(System.getProperty("user.home"));
        Path vaadinRoot = home.resolve(".vaadin");
        if (Files.isDirectory(vaadinRoot)) {
            try (Stream<Path> dirs = Files.list(vaadinRoot)) {
                List<Path> nodeDirs = dirs
                        .filter(Files::isDirectory)
                        .filter(p -> p.getFileName().toString().startsWith("node-v"))
                        .sorted()
                        .toList();
                for (int i = nodeDirs.size() - 1; i >= 0; i--) {
                    Path node = nodeDirs.get(i).resolve("bin/node");
                    if (Files.isExecutable(node)) {
                        return Optional.of(node);
                    }
                }
            }
        }

        return Optional.empty();
    }

    private static String readAll(InputStream input) throws IOException {
        return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }
}
