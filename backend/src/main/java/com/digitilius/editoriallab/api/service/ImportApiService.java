// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.ImportStatus;
import com.digitilius.editoriallab.api.generated.model.ModelImport;
import com.digitilius.editoriallab.entity.Converter;
import com.digitilius.editoriallab.entity.Import;
import com.digitilius.editoriallab.service.ImportNotFoundException;
import com.digitilius.editoriallab.service.ImportService;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;

/**
 * Import operations of the API: {@code POST /imports} and {@code GET /imports/{id}}.
 */
@Service("editlab_ImportApiService")
public class ImportApiService {

    private static final byte[] ZIP_SIGNATURE = {'P', 'K', 3, 4};

    private final ImportService importService;

    public ImportApiService(ImportService importService) {
        this.importService = importService;
    }

    public ModelImport create(@Nullable MultipartFile file, @Nullable UUID officeId) {
        if (file == null || file.isEmpty()) {
            throw validation("file is required");
        }
        if (officeId == null) {
            throw validation("office is required");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException exception) {
            throw validation("file cannot be read");
        }
        if (content.length < ZIP_SIGNATURE.length
                || !Arrays.equals(content, 0, ZIP_SIGNATURE.length, ZIP_SIGNATURE, 0, ZIP_SIGNATURE.length)) {
            throw validation("file is not a docx document");
        }
        return toApi(importService.importDocx(officeId, content));
    }

    public ModelImport get(UUID importId) {
        return importService.find(importId)
                .map(this::toApi)
                .orElseThrow(() -> new ImportNotFoundException(importId));
    }

    private ModelImport toApi(Import source) {
        ModelImport model = new ModelImport(source.getId(), ImportStatus.fromValue(source.getStatus().name()
                .toLowerCase(java.util.Locale.ROOT)));
        model.setWarnings(importService.warnings(source));
        Converter converter = source.getConverter();
        if (converter != null) {
            model.setConverter(ModelImport.ConverterEnum.fromValue(converter.getId()));
        }
        return model;
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }
}
