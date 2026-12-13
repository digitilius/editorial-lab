// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import io.jmix.core.FileRef;
import io.jmix.core.FileStorage;
import io.jmix.core.FileStorageLocator;
import org.springframework.stereotype.Component;

import java.io.InputStream;

/**
 * {@link ContentStorage} over the default Jmix {@link FileStorage}.
 * <p>
 * The local file storage chooses the physical layout itself (date folders); the last segment of the key
 * becomes the stored file name. An object storage implementation would use the whole key as the object key.
 */
@Component("editlab_ContentStorage")
public class JmixContentStorage implements ContentStorage {

    private final FileStorageLocator fileStorageLocator;

    public JmixContentStorage(FileStorageLocator fileStorageLocator) {
        this.fileStorageLocator = fileStorageLocator;
    }

    @Override
    public FileRef store(String key, InputStream content) {
        String fileName = key.substring(key.lastIndexOf('/') + 1);
        return storage().saveStream(fileName, content);
    }

    @Override
    public InputStream open(FileRef file) {
        return fileStorageLocator.getByName(file.getStorageName()).openStream(file);
    }

    @Override
    public void delete(FileRef file) {
        fileStorageLocator.getByName(file.getStorageName()).removeFile(file);
    }

    private FileStorage storage() {
        return fileStorageLocator.getDefault();
    }
}
