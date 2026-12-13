// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.files.FileKind;
import com.digitilius.editoriallab.files.ServedFile;
import com.digitilius.editoriallab.files.SignedFileSource;
import io.jmix.core.DataManager;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/**
 * Resolves images for signed {@code /files/media/{id}} URLs.
 */
@Component("editlab_MediaFileSource")
public class MediaFileSource implements SignedFileSource {

    private final DataManager dataManager;

    public MediaFileSource(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    @Override
    public FileKind kind() {
        return FileKind.MEDIA;
    }

    @Override
    public Optional<ServedFile> find(UUID id) {
        return dataManager.load(Media.class).id(id).optional()
                .filter(media -> media.getFile() != null)
                .flatMap(media -> ImageType.fromFileName(media.getFile().getFileName())
                        .map(type -> new ServedFile(media.getFile(), type.contentType(),
                                media.getFile().getFileName(), false)));
    }
}
