// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.Converter;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Import;
import com.digitilius.editoriallab.entity.ImportFormat;
import com.digitilius.editoriallab.entity.ImportStatus;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.files.ContentStorage;
import com.digitilius.editoriallab.files.JmixContentStorage;
import com.digitilius.editoriallab.scheduler.UnusedImportCleanupSchedulerConfiguration;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.github.kagkarlsson.scheduler.task.Task;
import io.jmix.core.DataManager;
import io.jmix.core.FileRef;
import io.jmix.core.FileStorage;
import io.jmix.core.FileStorageLocator;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
@TestPropertySource(properties = "editorial.imports.unused-retention=1d")
class UnusedImportCleanupServiceTest {

    private static final OffsetDateTime STALE_CREATED = OffsetDateTime.now().minusDays(8);
    private static final OffsetDateTime FRESH_CREATED = OffsetDateTime.now().minusHours(1);

    @Autowired
    DataManager dataManager;

    @Autowired
    ContentStorage contentStorage;

    @Autowired
    UnusedImportCleanupService cleanupService;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    FileStorageLocator fileStorageLocator;

    @Autowired
    UserRepository userRepository;

    @Autowired
    List<Task<?>> schedulerTasks;

    final List<EditorialOffice> offices = new ArrayList<>();

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        for (EditorialOffice office : offices) {
            List<Import> imports = dataManager.load(Import.class)
                    .query("select i from editlab_Import i where i.office.id = :officeId")
                    .parameter("officeId", office.getId())
                    .list();
            if (!imports.isEmpty()) {
                dataManager.save(new SaveContext()
                        .removing(imports)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
            }
            List<Article> articles = dataManager.load(Article.class)
                    .query("select a from editlab_Article a where a.office.id = :officeId")
                    .parameter("officeId", office.getId())
                    .list();
            if (!articles.isEmpty()) {
                dataManager.save(new SaveContext()
                        .removing(articles)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
            }
            List<Membership> memberships = dataManager.load(Membership.class)
                    .query("select m from editlab_Membership m where m.office.id = :officeId")
                    .parameter("officeId", office.getId())
                    .list();
            if (!memberships.isEmpty()) {
                dataManager.save(new SaveContext()
                        .removing(memberships)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
            }
        }
        if (!offices.isEmpty()) {
            dataManager.save(new SaveContext()
                    .removing(offices)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        }
        offices.clear();
    }

    @Test
    void runOnceRemovesOnlyStaleUnusedImportsAndFiles() {
        EditorialOffice office = saveOffice();
        User admin = (User) userRepository.loadUserByUsername("admin");
        Membership membership = saveMembership(admin, office);

        StagedImportFixture staleDone = createUnusedImport(office, ImportStatus.DONE, true);
        backdateCreatedDate(staleDone.importId(), STALE_CREATED);

        StagedImportFixture staleFailed = createUnusedImport(office, ImportStatus.FAILED, false);
        backdateCreatedDate(staleFailed.importId(), STALE_CREATED);

        StagedImportFixture freshUnused = createUnusedImport(office, ImportStatus.DONE, true);
        backdateCreatedDate(freshUnused.importId(), FRESH_CREATED);

        StagedImportFixture staleUsed = createUnusedImport(office, ImportStatus.DONE, false);
        backdateCreatedDate(staleUsed.importId(), STALE_CREATED);
        linkImportToArticle(staleUsed.importId(), office, membership);

        UnusedImportCleanupResult result = cleanupService.runOnce();

        assertThat(result.importsRemoved()).isEqualTo(2);
        assertThat(result.filesRemoved()).isEqualTo(3);
        assertThat(result.failures()).isZero();

        assertImportAbsent(staleDone.importId());
        assertFileAbsent(staleDone.sourceFile());
        assertFileAbsent(staleDone.stagedFile());

        assertImportAbsent(staleFailed.importId());
        assertFileAbsent(staleFailed.sourceFile());

        assertImportPresent(freshUnused.importId());
        assertFilePresent(freshUnused.sourceFile());
        assertFilePresent(freshUnused.stagedFile());

        assertImportPresent(staleUsed.importId());
        assertFilePresent(staleUsed.sourceFile());
    }

    @Test
    void recurringCleanupTaskBeanIsRegistered() {
        Optional<Task<?>> task = schedulerTasks.stream()
                .filter(candidate -> UnusedImportCleanupSchedulerConfiguration.TASK_NAME.equals(candidate.getName()))
                .findFirst();
        assertThat(task).isPresent();
        assertThat(Void.class).isEqualTo(task.orElseThrow().getDataClass());
    }

    @Nested
    @org.springframework.context.annotation.Import(FailingDeleteStorageConfiguration.class)
    class WhenContentStorageDeleteFailsForOneImport {

        @Autowired
        FailingDeleteTarget failingDeleteTarget;

        @Test
        void otherStaleImportsAreStillRemoved() {
            EditorialOffice office = saveOffice();

            StagedImportFixture good = createUnusedImport(office, ImportStatus.DONE, true);
            backdateCreatedDate(good.importId(), STALE_CREATED);

            StagedImportFixture bad = createUnusedImport(office, ImportStatus.FAILED, false);
            backdateCreatedDate(bad.importId(), STALE_CREATED);
            Import badRow = dataManager.load(Import.class).id(bad.importId()).one();
            failingDeleteTarget.failOnDelete(badRow.getFile());

            UnusedImportCleanupResult result = cleanupService.runOnce();

            assertThat(result.importsRemoved()).isEqualTo(1);
            assertThat(result.failures()).isEqualTo(1);

            assertImportAbsent(good.importId());
            assertFileAbsent(good.sourceFile());
            assertFileAbsent(good.stagedFile());

            assertImportPresent(bad.importId());
            assertFilePresent(bad.sourceFile());
        }
    }

    private EditorialOffice saveOffice() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Cleanup office " + UUID.randomUUID());
        office.setSlug("cleanup-" + UUID.randomUUID());
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private Membership saveMembership(User user, EditorialOffice office) {
        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        return dataManager.save(membership);
    }

    private StagedImportFixture createUnusedImport(
            EditorialOffice office, ImportStatus status, boolean withStagedImage) {
        Import importRow = dataManager.create(Import.class);
        importRow.setOffice(office);
        importRow.setSourceKind(ImportFormat.DOCX);
        importRow.setConverter(Converter.PANDOC);
        importRow.setStatus(status);
        String keyPrefix = "office-" + office.getId() + "/imports/" + importRow.getId();
        FileRef sourceFile =
                contentStorage.store(keyPrefix + "/source.docx", bytes("source-" + importRow.getId()));
        importRow.setFile(sourceFile);
        FileRef stagedFile = null;
        if (withStagedImage) {
            UUID mediaId = UUID.randomUUID();
            stagedFile = contentStorage.store(
                    keyPrefix + "/media/" + mediaId + ".png", bytes("image-" + mediaId));
            ArrayNode staged = objectMapper.createArrayNode();
            ObjectNode entry = staged.addObject();
            entry.put("mediaId", mediaId.toString());
            entry.put("file", stagedFile.toString());
            entry.put("alt", "alt");
            importRow.setStagedMedia(staged.toString());
        }
        importRow = dataManager.save(importRow);
        return new StagedImportFixture(importRow.getId(), sourceFile, stagedFile);
    }

    private void linkImportToArticle(UUID importId, EditorialOffice office, Membership author) {
        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Linked article");
        article.setAuthor(author);
        article.setSource(ArticleSource.UPLOAD);
        article = dataManager.save(article);
        Import importRow = dataManager.load(Import.class).id(importId).one();
        importRow.setArticle(article);
        dataManager.save(importRow);
    }

    private void backdateCreatedDate(UUID importId, OffsetDateTime createdDate) {
        jdbcTemplate.update(
                "UPDATE EDITLAB_IMPORT SET CREATED_DATE = ? WHERE ID = ?",
                Timestamp.from(createdDate.toInstant()),
                importId);
    }

    private static ByteArrayInputStream bytes(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }

    private void assertImportPresent(UUID importId) {
        assertThat(dataManager.load(Import.class).id(importId).optional()).isPresent();
    }

    private void assertImportAbsent(UUID importId) {
        assertThat(dataManager.load(Import.class).id(importId).optional()).isEmpty();
    }

    private void assertFilePresent(FileRef fileRef) {
        assertThat(fileStorage().fileExists(fileRef)).isTrue();
    }

    private void assertFileAbsent(FileRef fileRef) {
        assertThat(fileStorage().fileExists(fileRef)).isFalse();
    }

    private FileStorage fileStorage() {
        return fileStorageLocator.getDefault();
    }

    private record StagedImportFixture(UUID importId, FileRef sourceFile, FileRef stagedFile) {
    }

    static final class FailingDeleteTarget {

        private volatile String fileRefToFail;

        void failOnDelete(FileRef fileRef) {
            this.fileRefToFail = fileRef.toString();
        }

        boolean shouldFail(FileRef fileRef) {
            return fileRefToFail != null && fileRefToFail.equals(fileRef.toString());
        }
    }

    @TestConfiguration
    static class FailingDeleteStorageConfiguration {

        @Bean
        FailingDeleteTarget failingDeleteTarget() {
            return new FailingDeleteTarget();
        }

        @Bean
        @Primary
        ContentStorage failingContentStorage(
                @Qualifier("editlab_ContentStorage") JmixContentStorage delegate, FailingDeleteTarget target) {
            return new ContentStorage() {
                @Override
                public FileRef store(String key, InputStream content) {
                    return delegate.store(key, content);
                }

                @Override
                public InputStream open(FileRef file) {
                    return delegate.open(file);
                }

                @Override
                public void delete(FileRef file) {
                    if (target.shouldFail(file)) {
                        throw new IllegalStateException("Simulated delete failure");
                    }
                    delegate.delete(file);
                }
            };
        }
    }
}