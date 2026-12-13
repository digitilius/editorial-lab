// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.Export;
import com.digitilius.editoriallab.api.generated.model.ExportFormat;
import com.digitilius.editoriallab.api.generated.model.ExportVersionRequest;
import com.digitilius.editoriallab.files.FileKind;
import com.digitilius.editoriallab.files.SignedUrlService;
import com.digitilius.editoriallab.service.ExportService;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * {@code POST /versions/{id}/exports}: builds the file and returns it with a signed download URL.
 */
@Service("editlab_ExportApiService")
public class ExportApiService {

    private final ExportService exportService;
    private final SignedUrlService signedUrlService;

    public ExportApiService(ExportService exportService, SignedUrlService signedUrlService) {
        this.exportService = exportService;
        this.signedUrlService = signedUrlService;
    }

    public Export export(UUID versionId, @Nullable ExportVersionRequest request) {
        if (request == null || request.getFormat() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "format is required");
        }
        com.digitilius.editoriallab.entity.ExportFormat format =
                com.digitilius.editoriallab.entity.ExportFormat.fromId(request.getFormat().getValue());
        com.digitilius.editoriallab.entity.Export export = exportService.export(versionId, format);
        return new Export(export.getId(), ExportFormat.fromValue(format.getId()),
                signedUrlService.issue(FileKind.EXPORT, export.getId()).url());
    }
}
