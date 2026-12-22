// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.SourceDocumentKind;
import com.digitilius.editoriallab.files.FileKind;
import com.digitilius.editoriallab.files.ServedFile;
import com.digitilius.editoriallab.files.SignedFileSource;
import io.jmix.core.DataManager;
import io.jmix.core.FileRef;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves stored writer source files for signed {@code /files/source/{id}} URLs. Serves the original upload
 * bytes with a sanitized attachment name derived from the source title.
 */
@Component("editlab_SourceFileSource")
public class SourceFileSource implements SignedFileSource {

    private final DataManager dataManager;

    public SourceFileSource(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    @Override
    public FileKind kind() {
        return FileKind.SOURCE;
    }

    @Override
    public Optional<ServedFile> find(UUID id) {
        return dataManager.load(SourceDocument.class).id(id).optional()
                .filter(source -> source.getKind() == SourceDocumentKind.FILE && source.getFile() != null)
                .map(source -> toServedFile(source, source.getFile()));
    }

    private ServedFile toServedFile(SourceDocument source, FileRef file) {
        String extension = extensionOf(file);
        String downloadName = sanitizeDownloadName(source.getTitle()) + "." + extension;
        return new ServedFile(file, contentType(extension), downloadName, true);
    }

    private static String extensionOf(FileRef file) {
        String stored = file.getFileName();
        int dot = stored.lastIndexOf('.');
        return dot < 0 ? stored : stored.substring(dot + 1);
    }

    static String contentType(String extension) {
        return switch (extension.toLowerCase(Locale.ROOT)) {
            case "txt" -> "text/plain; charset=utf-8";
            case "md" -> "text/markdown; charset=utf-8";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            default -> "application/octet-stream";
        };
    }

    static String sanitizeDownloadName(String title) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < title.length(); i++) {
            char ch = title.charAt(i);
            if (ch == '/' || ch == '\\' || ch < 0x20) {
                continue;
            }
            builder.append(ch);
        }
        String sanitized = builder.toString().strip();
        return sanitized.isEmpty() ? "source" : sanitized;
    }
}