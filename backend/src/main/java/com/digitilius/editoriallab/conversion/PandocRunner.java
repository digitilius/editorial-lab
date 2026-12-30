// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs Pandoc as a separate process (step 1.6): docx and markdown to the Pandoc JSON AST, and the AST
 * back to markdown or docx.
 * <p>
 * Every run is bounded: input size, output size and wall-clock time; the process is killed when a limit
 * is exceeded. Untrusted input (docx, markdown) is always converted with {@code --sandbox}, so Pandoc
 * reads no files and makes no network requests besides its input. Export to docx needs to read image
 * files and therefore runs without the sandbox; image targets in the AST are checked first and must be
 * relative paths inside the resource directory.
 * <p>
 * Document text is never logged; error messages carry only a short, truncated Pandoc diagnostic.
 */
public class PandocRunner {

    private static final Logger log = LoggerFactory.getLogger(PandocRunner.class);

    private static final int STDERR_LIMIT = 64 * 1024;
    private static final int DIAGNOSTIC_LENGTH = 500;

    private final PandocProperties properties;
    private final ObjectMapper objectMapper;

    public PandocRunner(PandocProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * Converts a docx file to the Pandoc JSON AST. Images are extracted into {@code workDir/media/};
     * image targets in the AST are relative to {@code workDir} ({@code ./media/...}).
     */
    public String docxToAst(Path docx, Path workDir) {
        long size;
        try {
            size = Files.size(docx);
        } catch (IOException e) {
            throw new PandocException(PandocException.Reason.INVALID_INPUT, "Cannot read the docx file", e);
        }
        requireInputSize(size);
        byte[] out = run(List.of(
                "--sandbox", "-f", "docx", "-t", "json", "--track-changes=accept", "--extract-media=.",
                docx.toAbsolutePath().toString()), null, workDir);
        return new String(out, StandardCharsets.UTF_8);
    }

    /** Converts a docx file to plain text (sandboxed). */
    public String docxToPlain(Path docx, Path workDir) {
        long size;
        try {
            size = Files.size(docx);
        } catch (IOException e) {
            throw new PandocException(PandocException.Reason.INVALID_INPUT, "Cannot read the docx file", e);
        }
        requireInputSize(size);
        byte[] out = run(List.of(
                "--sandbox", "-f", "docx", "-t", "plain", "--wrap=none", "--track-changes=accept",
                docx.toAbsolutePath().toString()), null, workDir);
        return new String(out, StandardCharsets.UTF_8).strip();
    }

    /** Converts GitHub-flavoured markdown to the Pandoc JSON AST. */
    public String markdownToAst(String markdown) {
        return runText(List.of("--sandbox", "-f", "gfm", "-t", "json"), markdown);
    }

    /** Converts an HTML fragment to the Pandoc JSON AST (used for HTML tables inside markdown). */
    public String htmlToAst(String html) {
        return runText(List.of("--sandbox", "-f", "html", "-t", "json"), html);
    }

    /** Converts the Pandoc JSON AST to GitHub-flavoured markdown without line wrapping. */
    public String astToMarkdown(String astJson) {
        return runText(List.of("--sandbox", "-f", "json", "-t", "gfm", "--wrap=none"), astJson);
    }

    /** Converts the Pandoc JSON AST to HTML5 (sandboxed). */
    public String astToHtml(String astJson) {
        return runText(List.of("--sandbox", "-f", "json", "-t", "html", "--wrap=none"), astJson);
    }

    /**
     * Writes the Pandoc JSON AST as a docx file. Image targets must be relative paths inside
     * {@code resourceDir}, which is also the working directory of the run.
     */
    public void astToDocx(String astJson, Path resourceDir, Path output) {
        byte[] input = astJson.getBytes(StandardCharsets.UTF_8);
        requireInputSize(input.length);
        requireSafeImageTargets(astJson);
        run(List.of("-f", "json", "-t", "docx", "--resource-path=.", "-o", output.toAbsolutePath().toString()),
                input, resourceDir);
    }

    /** First line of {@code pandoc --version}, for example {@code pandoc 3.14}. */
    public String version() {
        String text = new String(run(List.of("--version"), null, null), StandardCharsets.UTF_8);
        int newline = text.indexOf('\n');
        return (newline < 0 ? text : text.substring(0, newline)).trim();
    }

    private String runText(List<String> args, String input) {
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
        requireInputSize(bytes.length);
        return new String(run(args, bytes, null), StandardCharsets.UTF_8);
    }

    private void requireInputSize(long size) {
        if (size > properties.getMaxInputSize().toBytes()) {
            throw new PandocException(PandocException.Reason.INPUT_TOO_LARGE,
                    "Input of " + size + " bytes exceeds the limit of " + properties.getMaxInputSize());
        }
    }

    private void requireSafeImageTargets(String astJson) {
        JsonNode root;
        try {
            root = objectMapper.readTree(astJson);
        } catch (JacksonException e) {
            throw new PandocException(PandocException.Reason.INVALID_INPUT, "The AST is not valid JSON", e);
        }
        List<String> targets = new ArrayList<>();
        collectImageTargets(root, targets);
        for (String target : targets) {
            if (!isSafeRelativePath(target)) {
                throw new PandocException(PandocException.Reason.INVALID_INPUT,
                        "Image target must be a relative path inside the resource directory");
            }
        }
    }

    private static void collectImageTargets(JsonNode node, List<String> targets) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            JsonNode type = node.get("t");
            JsonNode content = node.get("c");
            // Image: [attr, inlines, [target, title]]
            if (type != null && "Image".equals(type.asString()) && content != null && content.isArray()
                    && content.size() == 3 && content.get(2).isArray() && content.get(2).size() > 0) {
                targets.add(content.get(2).get(0).asString());
            }
            for (JsonNode child : node.values()) {
                collectImageTargets(child, targets);
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                collectImageTargets(child, targets);
            }
        }
    }

    static boolean isSafeRelativePath(String target) {
        if (target == null || target.isBlank() || target.indexOf(':') >= 0 || target.indexOf('\\') >= 0
                || target.startsWith("/") || target.startsWith("~")) {
            return false;
        }
        for (String segment : target.split("/")) {
            if (segment.equals("..")) {
                return false;
            }
        }
        return true;
    }

    private byte[] run(List<String> args, byte[] stdin, Path workDir) {
        List<String> command = new ArrayList<>();
        command.add(properties.getExecutable());
        command.addAll(args);
        ProcessBuilder builder = new ProcessBuilder(command);
        if (workDir != null) {
            builder.directory(workDir.toFile());
        }
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new PandocException(PandocException.Reason.NOT_AVAILABLE,
                    "Cannot start Pandoc (" + properties.getExecutable() + ")", e);
        }

        AtomicBoolean outputOverflow = new AtomicBoolean();
        BoundedReader stdout = new BoundedReader(process.getInputStream(),
                properties.getMaxOutputSize().toBytes(), () -> {
                    outputOverflow.set(true);
                    process.destroyForcibly();
                });
        BoundedReader stderr = new BoundedReader(process.getErrorStream(), STDERR_LIMIT, () -> { });
        Thread outThread = Thread.ofVirtual().name("pandoc-stdout").start(stdout);
        Thread errThread = Thread.ofVirtual().name("pandoc-stderr").start(stderr);
        Thread inThread = Thread.ofVirtual().name("pandoc-stdin").start(() -> writeStdin(process, stdin));

        try {
            boolean finished = process.waitFor(properties.getTimeout().toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
                throw new PandocException(PandocException.Reason.TIMEOUT,
                        "Pandoc did not finish within " + properties.getTimeout());
            }
            outThread.join();
            errThread.join();
            inThread.join();
        } catch (InterruptedException e) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new PandocException(PandocException.Reason.FAILED, "Interrupted while waiting for Pandoc", e);
        }

        if (outputOverflow.get()) {
            throw new PandocException(PandocException.Reason.OUTPUT_TOO_LARGE,
                    "Pandoc output exceeds the limit of " + properties.getMaxOutputSize());
        }
        int exitCode = process.exitValue();
        if (exitCode != 0) {
            String diagnostic = truncate(new String(stderr.bytes(), StandardCharsets.UTF_8));
            log.debug("Pandoc exited with code {}", exitCode);
            throw new PandocException(PandocException.Reason.FAILED,
                    "Pandoc exited with code " + exitCode + ": " + diagnostic);
        }
        return stdout.bytes();
    }

    private static void writeStdin(Process process, byte[] stdin) {
        try (OutputStream out = process.getOutputStream()) {
            if (stdin != null) {
                out.write(stdin);
            }
        } catch (IOException e) {
            // The process exited or was killed early; the exit code or the limit reports the failure.
        }
    }

    private static String truncate(String text) {
        String trimmed = text.strip();
        return trimmed.length() <= DIAGNOSTIC_LENGTH ? trimmed : trimmed.substring(0, DIAGNOSTIC_LENGTH) + "...";
    }

    /** Drains a stream, keeping at most {@code limit} bytes; calls {@code onOverflow} once when exceeded. */
    private static final class BoundedReader implements Runnable {

        private final InputStream in;
        private final long limit;
        private final Runnable onOverflow;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private boolean overflow;

        BoundedReader(InputStream in, long limit, Runnable onOverflow) {
            this.in = in;
            this.limit = limit;
            this.onOverflow = onOverflow;
        }

        @Override
        public void run() {
            byte[] chunk = new byte[8192];
            try (in) {
                int read;
                while ((read = in.read(chunk)) >= 0) {
                    if (overflow) {
                        continue;
                    }
                    if (buffer.size() + (long) read > limit) {
                        overflow = true;
                        onOverflow.run();
                        continue;
                    }
                    buffer.write(chunk, 0, read);
                }
            } catch (IOException e) {
                // The process was killed; the caller reports the reason.
            }
        }

        byte[] bytes() {
            return buffer.toByteArray();
        }
    }
}
