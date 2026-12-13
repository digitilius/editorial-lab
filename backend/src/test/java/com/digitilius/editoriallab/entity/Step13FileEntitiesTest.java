// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;

import java.util.List;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.FileRef;
import io.jmix.data.PersistenceHints;
import io.jmix.core.FileStorage;
import io.jmix.core.FileStorageLocator;
import io.jmix.core.security.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for step 1.3.3 entities: Media, Import, Export with local file storage.
 */
@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
public class Step13FileEntitiesTest {

    private static final String SAMPLE_DOCUMENT = "{\"schemaVersion\":1}";
    private static final String SAMPLE_HASH = "a".repeat(64);
    private static final byte[] FILE_BYTES = "step-1.3.3-file".getBytes(StandardCharsets.UTF_8);

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    FileStorageLocator fileStorageLocator;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion textVersion;
    Media media;
    Import pasteImport;
    Import docxImport;
    Export export;
    final List<FileRef> storedFiles = new ArrayList<>();

    @Test
    void storesFilesAndPersistsMediaImportAndExport() throws Exception {
        User admin = (User) userRepository.loadUserByUsername("admin");
        FileStorage fileStorage = fileStorageLocator.getDefault();
        FileRef sharedFileRef = fileStorage.saveStream("test.bin", new ByteArrayInputStream(FILE_BYTES));
        storedFiles.add(sharedFileRef);

        office = dataManager.create(EditorialOffice.class);
        office.setName("File entities test office");
        office.setSlug("file-entities-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        pasteImport = dataManager.create(Import.class);
        pasteImport.setOffice(office);
        pasteImport.setSourceKind(ImportFormat.PASTE);
        pasteImport = dataManager.save(pasteImport);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("File test article");
        article.setAuthor(membership);
        article.setSource(ArticleSource.UPLOAD);
        article = dataManager.save(article);

        docxImport = dataManager.create(Import.class);
        docxImport.setOffice(office);
        docxImport.setArticle(article);
        docxImport.setSourceKind(ImportFormat.DOCX);
        docxImport.setFile(sharedFileRef);
        docxImport.setConverter(Converter.PANDOC);
        docxImport = dataManager.save(docxImport);

        textVersion = dataManager.create(TextVersion.class);
        textVersion.setArticle(article);
        textVersion.setOffice(office);
        textVersion.setNumber(1);
        textVersion.setDocument(SAMPLE_DOCUMENT);
        textVersion.setPlainText("plain");
        textVersion.setHash(SAMPLE_HASH);
        textVersion.setReason(VersionReason.MANUAL);
        textVersion.setCommittedBy(membership);
        textVersion = dataManager.save(textVersion);

        media = dataManager.create(Media.class);
        media.setArticle(article);
        media.setOffice(office);
        media.setFile(sharedFileRef);
        media = dataManager.save(media);

        export = dataManager.create(Export.class);
        export.setTextVersion(textVersion);
        export.setOffice(office);
        export.setFormat(ExportFormat.MD);
        export.setFile(sharedFileRef);
        export.setCreatedByMembership(membership);
        export = dataManager.save(export);

        Import loadedPaste = dataManager.load(Import.class).id(pasteImport.getId()).one();
        Import loadedDocx = dataManager.load(Import.class).id(docxImport.getId()).one();
        Media loadedMedia = dataManager.load(Media.class).id(media.getId()).one();
        Export loadedExport = dataManager.load(Export.class).id(export.getId()).one();

        assertThat(loadedPaste.getArticle()).isNull();
        assertThat(loadedPaste.getStatus()).isEqualTo(ImportStatus.PENDING);
        assertThat(loadedPaste.getSourceKind()).isEqualTo(ImportFormat.PASTE);
        assertThat(loadedPaste.getFile()).isNull();

        assertThat(loadedDocx.getArticle().getId()).isEqualTo(article.getId());
        assertThat(loadedDocx.getConverter()).isEqualTo(Converter.PANDOC);
        assertThat(loadedDocx.getStatus()).isEqualTo(ImportStatus.PENDING);

        assertThat(loadedMedia.getKind()).isEqualTo(MediaKind.IMAGE);
        assertThat(loadedMedia.getOffice().getId()).isEqualTo(office.getId());

        assertThat(loadedExport.getFormat()).isEqualTo(ExportFormat.MD);
        assertThat(loadedExport.getCreatedByMembership().getId()).isEqualTo(membership.getId());

        assertThat(ImportFormat.fromId("docx")).isEqualTo(ImportFormat.DOCX);
        assertThat(ImportStatus.fromId(ImportStatus.DONE.getId())).isEqualTo(ImportStatus.DONE);
        assertThat(Converter.fromId("docx4j")).isEqualTo(Converter.DOCX4J);
        assertThat(ExportFormat.fromId("md")).isEqualTo(ExportFormat.MD);
        assertThat(MediaKind.fromId("image")).isEqualTo(MediaKind.IMAGE);

        try (var input = fileStorage.openStream(loadedMedia.getFile())) {
            byte[] read = input.readAllBytes();
            assertThat(read).isEqualTo(FILE_BYTES);
        }
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        removeFresh(export);
        removeFresh(media);
        removeFresh(docxImport);
        removeFresh(pasteImport);
        removeFresh(textVersion);
        removeFresh(article);
        removeFresh(membership);
        removeFresh(office);

        FileStorage fileStorage = fileStorageLocator.getDefault();
        for (FileRef fileRef : storedFiles) {
            if (fileRef != null && fileStorage.fileExists(fileRef)) {
                fileStorage.removeFile(fileRef);
            }
        }
        storedFiles.clear();
    }

    private void removeFresh(Object entity) {
        if (!(entity instanceof BasicEntity basic) || basic.getId() == null) {
            return;
        }
        dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }
}