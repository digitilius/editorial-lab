// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.conversion.DocumentExportConverter;
import com.digitilius.editoriallab.document.MediaReferences;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Export;
import com.digitilius.editoriallab.entity.ExportFormat;
import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.files.ContentStorage;
import com.digitilius.editoriallab.security.CurrentUserService;
import com.digitilius.editoriallab.security.NotOfficeMemberException;
import io.jmix.core.DataManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.FileSystemUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Exports a text version to docx or markdown and stores the file as an {@link Export}.
 * <p>
 * Markdown with images is a zip ({@code article.md} plus {@code media/}); markdown without images is a
 * plain {@code .md} file. Access follows the visibility of the version's article.
 */
@Service("editlab_ExportService")
public class ExportService {

    public static final String MARKDOWN_CONTENT_TYPE = "text/markdown; charset=UTF-8";
    public static final String DOCX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    public static final String ZIP_CONTENT_TYPE = "application/zip";

    private final DataManager dataManager;
    private final VersionService versionService;
    private final CurrentUserService currentUserService;
    private final MembershipService membershipService;
    private final DocumentExportConverter exportConverter;
    private final ContentStorage contentStorage;
    private final EventLog eventLog;
    private final ObjectMapper objectMapper;

    public ExportService(DataManager dataManager,
                         VersionService versionService,
                         CurrentUserService currentUserService,
                         MembershipService membershipService,
                         DocumentExportConverter exportConverter,
                         ContentStorage contentStorage,
                         EventLog eventLog,
                         ObjectMapper objectMapper) {
        this.dataManager = dataManager;
        this.versionService = versionService;
        this.currentUserService = currentUserService;
        this.membershipService = membershipService;
        this.exportConverter = exportConverter;
        this.contentStorage = contentStorage;
        this.eventLog = eventLog;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public Export export(UUID versionId, ExportFormat format) {
        TextVersion version = versionService.get(versionId).orElseThrow(() -> new VersionNotFoundException(versionId));
        Article article = version.getArticle();
        UUID userId = currentUserService.requireUserId();
        Membership membership = membershipService.findActiveMembership(userId, article.getOffice().getId())
                .orElseThrow(NotOfficeMemberException::new);
        JsonNode document = objectMapper.readTree(version.getDocument());
        Map<UUID, Media> media = loadMedia(article.getId(), MediaReferences.collect(document));

        Export export = dataManager.create(Export.class);
        RenderedFile rendered = render(document, format, media);
        String key = "office-" + article.getOffice().getId() + "/article-" + article.getId() + "/exports/"
                + export.getId() + "." + rendered.extension();
        export.setTextVersion(version);
        export.setOffice(article.getOffice());
        export.setFormat(format);
        export.setFile(contentStorage.store(key, new ByteArrayInputStream(rendered.content())));
        export.setCreatedByMembership(membership);
        Export saved = dataManager.save(export);
        eventLog.append(EventType.EXPORTED, article.getOffice(), article, membership, "export", saved.getId(),
                Map.of("format", format.getId(), "versionId", versionId.toString()));
        return saved;
    }

    private Map<UUID, Media> loadMedia(UUID articleId, Set<UUID> ids) {
        Map<UUID, Media> result = new HashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        dataManager.load(Media.class)
                .query("select m from editlab_Media m where m.article.id = :articleId and m.id in :ids")
                .parameter("articleId", articleId)
                .parameter("ids", List.copyOf(ids))
                .list()
                .forEach(item -> result.put(item.getId(), item));
        return result;
    }

    private RenderedFile render(JsonNode document, ExportFormat format, Map<UUID, Media> media) {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("editlab-export-");
            Map<UUID, String> paths = new HashMap<>();
            for (Media item : media.values()) {
                String fileName = item.getFile().getFileName();
                String extension = fileName.substring(fileName.lastIndexOf('.') + 1);
                paths.put(item.getId(), "media/" + item.getId() + "." + extension);
            }
            if (format == ExportFormat.DOCX) {
                Files.createDirectories(tempDir.resolve("media"));
                for (Map.Entry<UUID, String> entry : paths.entrySet()) {
                    try (InputStream in = contentStorage.open(media.get(entry.getKey()).getFile())) {
                        Files.copy(in, tempDir.resolve(entry.getValue()));
                    }
                }
                Path output = tempDir.resolve("article.docx");
                exportConverter.toDocx(document, paths::get, tempDir, output);
                return new RenderedFile(Files.readAllBytes(output), "docx");
            }
            String markdown = exportConverter.toMarkdown(document, paths::get);
            byte[] markdownBytes = markdown.getBytes(StandardCharsets.UTF_8);
            if (paths.isEmpty()) {
                return new RenderedFile(markdownBytes, "md");
            }
            return new RenderedFile(zip(markdownBytes, paths, media), "zip");
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        } finally {
            if (tempDir != null) {
                try {
                    FileSystemUtils.deleteRecursively(tempDir);
                } catch (IOException ignored) {
                    // The temporary directory is removed by the OS later.
                }
            }
        }
    }

    private byte[] zip(byte[] markdown, Map<UUID, String> paths, Map<UUID, Media> media) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("article.md"));
            zip.write(markdown);
            zip.closeEntry();
            for (Map.Entry<UUID, String> entry : paths.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getValue()));
                try (InputStream in = contentStorage.open(media.get(entry.getKey()).getFile())) {
                    in.transferTo(zip);
                }
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    /** Content type of a stored export file by its extension. */
    public static String contentType(String fileName) {
        if (fileName.endsWith(".docx")) {
            return DOCX_CONTENT_TYPE;
        }
        if (fileName.endsWith(".zip")) {
            return ZIP_CONTENT_TYPE;
        }
        return MARKDOWN_CONTENT_TYPE;
    }

    private record RenderedFile(byte[] content, String extension) {
    }
}
