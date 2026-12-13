// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Export;
import com.digitilius.editoriallab.files.FileKind;
import com.digitilius.editoriallab.files.ServedFile;
import com.digitilius.editoriallab.files.SignedFileSource;
import io.jmix.core.DataManager;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Resolves export files for signed {@code /files/export/{id}} URLs; they are served as downloads named
 * {@code article.<ext>}.
 */
@Component("editlab_ExportFileSource")
public class ExportFileSource implements SignedFileSource {

    private final DataManager dataManager;

    public ExportFileSource(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    @Override
    public FileKind kind() {
        return FileKind.EXPORT;
    }

    @Override
    public Optional<ServedFile> find(UUID id) {
        return dataManager.load(Export.class).id(id).optional()
                .filter(export -> export.getFile() != null)
                .map(export -> {
                    String stored = export.getFile().getFileName();
                    String extension = stored.substring(stored.lastIndexOf('.') + 1);
                    return new ServedFile(export.getFile(), ExportService.contentType(stored),
                            "article." + extension, true);
                });
    }
}
