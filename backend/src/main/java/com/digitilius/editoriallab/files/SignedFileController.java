// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.files;

import io.jmix.core.FileStorageException;
import io.jmix.core.security.SystemAuthenticator;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Serves stored files by signed URL, without a Bearer token, so that {@code <img>} tags and download links
 * work in the browser. Lives outside {@code /api/v1} and is not part of the OpenAPI contract.
 * <p>
 * An invalid, tampered or expired URL gets 403; a valid URL of a removed file gets 404.
 */
@RestController
public class SignedFileController {

    private final SignedUrlService signedUrlService;
    private final ContentStorage contentStorage;
    private final SystemAuthenticator systemAuthenticator;
    private final Map<FileKind, SignedFileSource> sources = new EnumMap<>(FileKind.class);

    public SignedFileController(SignedUrlService signedUrlService,
                                ContentStorage contentStorage,
                                SystemAuthenticator systemAuthenticator,
                                List<SignedFileSource> sources) {
        this.signedUrlService = signedUrlService;
        this.contentStorage = contentStorage;
        this.systemAuthenticator = systemAuthenticator;
        sources.forEach(source -> this.sources.put(source.kind(), source));
    }

    @GetMapping(SignedUrlService.PATH_PREFIX + "/{kind}/{id}")
    public ResponseEntity<Resource> download(@PathVariable String kind,
                                             @PathVariable String id,
                                             @RequestParam(required = false) @Nullable Long exp,
                                             @RequestParam(required = false) @Nullable String sig) {
        Optional<FileKind> fileKind = FileKind.fromPathSegment(kind);
        UUID fileId = parseUuid(id);
        if (fileKind.isEmpty() || fileId == null || exp == null
                || !signedUrlService.verify(fileKind.get(), fileId, exp, sig)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).headers(securityHeaders()).build();
        }
        SignedFileSource source = sources.get(fileKind.get());
        Optional<ServedFile> file = source == null
                ? Optional.empty()
                : systemAuthenticator.withSystem(() -> source.find(fileId));
        if (file.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).headers(securityHeaders()).build();
        }
        ServedFile served = file.get();
        Resource body;
        try {
            body = new InputStreamResource(contentStorage.open(served.file()));
        } catch (FileStorageException exception) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).headers(securityHeaders()).build();
        }
        HttpHeaders headers = securityHeaders();
        headers.setContentType(MediaType.parseMediaType(served.contentType()));
        headers.setCacheControl(CacheControl.maxAge(signedUrlService.secondsLeft(exp), TimeUnit.SECONDS)
                .cachePrivate());
        ContentDisposition.Builder disposition = served.attachment()
                ? ContentDisposition.attachment()
                : ContentDisposition.inline();
        headers.setContentDisposition(disposition.filename(served.fileName(), StandardCharsets.UTF_8).build());
        return new ResponseEntity<>(body, headers, HttpStatus.OK);
    }

    private static HttpHeaders securityHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Content-Security-Policy", "default-src 'none'; sandbox");
        headers.set("Referrer-Policy", "no-referrer");
        return headers;
    }

    @Nullable
    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
