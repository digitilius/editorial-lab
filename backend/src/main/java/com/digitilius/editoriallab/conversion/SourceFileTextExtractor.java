// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * Detects writer source file types and extracts plain text for persistence ({@code txt}, {@code md},
 * {@code docx} via Pandoc). PDF and other types are rejected with validation-oriented messages.
 */
@Component("editlab_SourceFileTextExtractor")
public class SourceFileTextExtractor {

    private static final byte[] ZIP_SIGNATURE = {'P', 'K', 3, 4};

    private final PandocRunner pandocRunner;

    public SourceFileTextExtractor(PandocRunner pandocRunner) {
        this.pandocRunner = pandocRunner;
    }

    /**
     * @param storageExtension canonical extension stored with the file ({@code txt}, {@code md}, or
     *                         {@code docx})
     */
    public record ExtractionResult(String text, String storageExtension) {}

    public ExtractionResult extract(byte[] content, @Nullable String originalFilename) {
        if (content.length == 0) {
            throw new IllegalArgumentException("file has no extractable text");
        }
        String extension = extensionOf(originalFilename);
        return switch (extension) {
            case "txt" -> textResult(SourceTextCharsetDecoder.decode(content), "txt");
            case "md", "markdown" -> textResult(SourceTextCharsetDecoder.decode(content), "md");
            case "docx" -> docxResult(content);
            case "pdf" -> throw new IllegalArgumentException("PDF sources are not supported yet");
            case null -> throw new IllegalArgumentException("Unsupported file type");
            default -> throw new IllegalArgumentException("Unsupported file type");
        };
    }

    private static ExtractionResult textResult(String text, String storageExtension) {
        if (text.strip().isEmpty()) {
            throw new IllegalArgumentException("file has no extractable text");
        }
        return new ExtractionResult(text, storageExtension);
    }

    private ExtractionResult docxResult(byte[] content) {
        if (content.length < ZIP_SIGNATURE.length
                || !Arrays.equals(content, 0, ZIP_SIGNATURE.length, ZIP_SIGNATURE, 0, ZIP_SIGNATURE.length)) {
            throw new IllegalArgumentException("File could not be converted");
        }
        Path workDir = null;
        try {
            workDir = Files.createTempDirectory("editlab-source-");
            Path docx = workDir.resolve("source.docx");
            Files.write(docx, content);
            String plain = pandocRunner.docxToPlain(docx, workDir).strip();
            if (plain.isEmpty()) {
                throw new IllegalArgumentException("file has no extractable text");
            }
            return new ExtractionResult(plain, "docx");
        } catch (IOException exception) {
            throw new IllegalArgumentException("File could not be converted", exception);
        } finally {
            if (workDir != null) {
                deleteRecursively(workDir);
            }
        }
    }

    @Nullable
    private static String extensionOf(@Nullable String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return null;
        }
        String name = originalFilename;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return null;
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static void deleteRecursively(Path dir) {
        try {
            FileSystemUtils.deleteRecursively(dir);
        } catch (IOException ignored) {
            // The OS removes the temp tree later.
        }
    }
}