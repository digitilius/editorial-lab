// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.conversion.DocumentImages;
import com.digitilius.editoriallab.conversion.DocumentImportConverter;
import com.digitilius.editoriallab.conversion.ImportedDocument;
import com.digitilius.editoriallab.conversion.PandocException;
import com.digitilius.editoriallab.conversion.StagedImage;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.Converter;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Import;
import com.digitilius.editoriallab.entity.ImportFormat;
import com.digitilius.editoriallab.entity.ImportStatus;
import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.files.ContentStorage;
import com.digitilius.editoriallab.files.FilesProperties;
import com.digitilius.editoriallab.security.CurrentUserService;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import io.jmix.core.DataManager;
import io.jmix.core.FileRef;
import jakarta.persistence.LockModeType;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.FileSystemUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Docx import: synchronous conversion into a staged document, and article creation from it.
 * <p>
 * The import keeps the converted document and its images (already stored, with their final
 * {@code mediaId}) until the uploader creates an article from it; an import is used once.
 */
@Service("editlab_ImportService")
public class ImportService {

    static final String UNSUPPORTED_IMAGES = "Удалены картинки в неподдерживаемом формате (поддерживаются png, jpeg, gif, webp)";
    static final String LARGE_IMAGES = "Удалены картинки больше допустимого размера";
    static final String FAILED = "Не удалось прочитать файл: это не документ Word (docx) или он повреждён";

    private final DataManager dataManager;
    private final CurrentUserService currentUserService;
    private final MembershipService membershipService;
    private final DocumentImportConverter importConverter;
    private final DocumentProcessor documentProcessor;
    private final ContentStorage contentStorage;
    private final FilesProperties filesProperties;
    private final ArticleService articleService;
    private final ObjectMapper objectMapper;

    public ImportService(DataManager dataManager,
                         CurrentUserService currentUserService,
                         MembershipService membershipService,
                         DocumentImportConverter importConverter,
                         DocumentProcessor documentProcessor,
                         ContentStorage contentStorage,
                         FilesProperties filesProperties,
                         ArticleService articleService,
                         ObjectMapper objectMapper) {
        this.dataManager = dataManager;
        this.currentUserService = currentUserService;
        this.membershipService = membershipService;
        this.importConverter = importConverter;
        this.documentProcessor = documentProcessor;
        this.contentStorage = contentStorage;
        this.filesProperties = filesProperties;
        this.articleService = articleService;
        this.objectMapper = objectMapper;
    }

    /**
     * Converts a docx file. A file Pandoc cannot read gives an import with status {@code failed}.
     *
     * @throws PandocException when Pandoc is not installed
     */
    @Transactional
    public Import importDocx(UUID officeId, byte[] docx) {
        UUID userId = currentUserService.requireUserId();
        membershipService.findActiveMembership(userId, officeId).orElseThrow(NotOfficeMemberException::new);
        EditorialOffice office = dataManager.load(EditorialOffice.class).id(officeId).one();

        Import result = dataManager.create(Import.class);
        result.setOffice(office);
        result.setSourceKind(ImportFormat.DOCX);
        result.setConverter(Converter.PANDOC);
        String keyPrefix = "office-" + officeId + "/imports/" + result.getId();
        result.setFile(contentStorage.store(keyPrefix + "/source.docx", new ByteArrayInputStream(docx)));

        List<FileRef> images = new ArrayList<>();
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("editlab-import-");
            Path source = tempDir.resolve("source.docx");
            Files.write(source, docx);
            Path workDir = Files.createDirectory(tempDir.resolve("work"));
            ImportedDocument imported = importConverter.fromDocx(source, workDir);
            stage(result, imported, workDir, keyPrefix, images);
        } catch (PandocException exception) {
            if (exception.getReason() == PandocException.Reason.NOT_AVAILABLE) {
                throw exception;
            }
            images.forEach(this::deleteQuietly);
            result.setStatus(ImportStatus.FAILED);
            result.setWarnings(json(List.of(FAILED)));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        } finally {
            if (tempDir != null) {
                deleteRecursively(tempDir);
            }
        }
        return dataManager.save(result);
    }

    @Transactional(readOnly = true)
    public Optional<Import> find(UUID importId) {
        return dataManager.load(Import.class).id(importId).optional();
    }

    /**
     * Creates a draft article from a done import of the current user and moves its images to the article.
     *
     * @throws ImportNotFoundException when the import is not visible or was uploaded by another user
     * @throws IllegalArgumentException when the import belongs to another office, is not done or was used
     */
    @Transactional
    public Article createArticle(UUID officeId,
                                 String title,
                                 @Nullable String requirementsText,
                                 @Nullable LocalDate deadline,
                                 UUID importId) {
        String username = currentUserService.requireUser().getUsername();
        Import source = dataManager.load(Import.class)
                .id(importId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .optional()
                .filter(found -> Objects.equals(found.getCreatedBy(), username))
                .orElseThrow(() -> new ImportNotFoundException(importId));
        if (!Objects.equals(source.getOffice().getId(), officeId)) {
            throw new IllegalArgumentException("The import belongs to another office");
        }
        if (source.getStatus() != ImportStatus.DONE || source.getDocument() == null) {
            throw new IllegalArgumentException("Only a done import can be used to create an article");
        }
        if (source.getArticle() != null) {
            throw new IllegalArgumentException("The import has already been used");
        }

        Article article = articleService.createFromImport(officeId, title, requirementsText, deadline,
                source.getDocument(), importId);
        for (JsonNode staged : readTree(source.getStagedMedia())) {
            Media media = dataManager.create(Media.class);
            media.setId(UUID.fromString(staged.path("mediaId").asString()));
            media.setArticle(article);
            media.setOffice(article.getOffice());
            media.setFile(FileRef.fromString(staged.path("file").asString()));
            JsonNode alt = staged.get("alt");
            media.setAlt(alt == null || alt.isNull() ? null : alt.asString());
            dataManager.save(media);
        }
        source.setArticle(article);
        dataManager.save(source);
        return article;
    }

    private void stage(Import result, ImportedDocument imported, Path workDir, String keyPrefix,
                       List<FileRef> images) throws IOException {
        List<String> warnings = new ArrayList<>(imported.warnings());
        ArrayNode staged = objectMapper.createArrayNode();
        Set<UUID> dropped = new HashSet<>();
        int unsupported = 0;
        int tooLarge = 0;
        long maxSize = filesProperties.getMaxImageSize().toBytes();
        for (StagedImage image : imported.images()) {
            Path path = workDir.resolve(image.source()).normalize();
            byte[] content = path.startsWith(workDir) && Files.isRegularFile(path) ? Files.readAllBytes(path) : null;
            Optional<ImageType> type = content == null ? Optional.empty() : ImageType.detect(content);
            if (type.isEmpty()) {
                dropped.add(image.mediaId());
                unsupported++;
                continue;
            }
            if (content.length > maxSize) {
                dropped.add(image.mediaId());
                tooLarge++;
                continue;
            }
            String key = keyPrefix + "/media/" + image.mediaId() + "." + type.get().extension();
            FileRef file = contentStorage.store(key, new ByteArrayInputStream(content));
            images.add(file);
            ObjectNode entry = staged.addObject();
            entry.put("mediaId", image.mediaId().toString());
            entry.put("file", file.toString());
            entry.put("alt", image.alt());
        }
        String documentJson = imported.document().json();
        if (!dropped.isEmpty()) {
            ObjectNode document = (ObjectNode) imported.document().document().deepCopy();
            DocumentImages.drop(document, dropped::contains, objectMapper);
            documentJson = documentProcessor.normalize(document.toString()).json();
        }
        if (unsupported > 0) {
            warnings.add(unsupported > 1 ? UNSUPPORTED_IMAGES + " (" + unsupported + ")" : UNSUPPORTED_IMAGES);
        }
        if (tooLarge > 0) {
            warnings.add(tooLarge > 1 ? LARGE_IMAGES + " (" + tooLarge + ")" : LARGE_IMAGES);
        }
        result.setDocument(documentJson);
        result.setStagedMedia(staged.toString());
        result.setWarnings(json(warnings));
        result.setStatus(ImportStatus.DONE);
    }

    /** Warnings of an import as a list (stored as a JSON array). */
    public List<String> warnings(Import source) {
        List<String> result = new ArrayList<>();
        if (source.getWarnings() != null) {
            readTree(source.getWarnings()).forEach(warning -> result.add(warning.asString()));
        }
        return result;
    }

    private String json(List<String> values) {
        return objectMapper.writeValueAsString(values);
    }

    private JsonNode readTree(@Nullable String json) {
        return json == null ? objectMapper.createArrayNode() : objectMapper.readTree(json);
    }

    private void deleteQuietly(FileRef file) {
        try {
            contentStorage.delete(file);
        } catch (RuntimeException ignored) {
            // A leftover staged file is harmless.
        }
    }

    private static void deleteRecursively(Path dir) {
        try {
            FileSystemUtils.deleteRecursively(dir);
        } catch (IOException ignored) {
            // The temporary directory is removed by the OS later.
        }
    }
}
