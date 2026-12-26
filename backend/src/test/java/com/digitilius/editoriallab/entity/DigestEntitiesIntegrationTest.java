// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.data.exception.UniqueConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DigestEntitiesIntegrationTest {

    private static final String IDX_UNQ_OFFICE_URL = "IDX_UNQ_EDITLAB_OFFICE_FEED_SOURCE_OFFICE_URL";

    @Autowired
    DataManager dataManager;

    private final List<UUID> officesToRemove = new ArrayList<>();

    @AfterEach
    void cleanup() {
        if (!officesToRemove.isEmpty()) {
            SaveContext removeContext = new SaveContext()
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
            for (UUID officeId : officesToRemove) {
                dataManager.load(EditorialOffice.class).id(officeId).optional()
                        .ifPresent(removeContext::removing);
            }
            dataManager.save(removeContext);
            officesToRemove.clear();
        }
    }

    @Test
    void booleanDefaultsAfterPersistAndReload() {
        EditorialOffice office = createOffice("digest-bool-defaults");
        OfficeFeedSource feedSource = dataManager.create(OfficeFeedSource.class);
        feedSource.setOffice(office);
        feedSource.setUrl("https://example.test/digest-bool-" + System.nanoTime());
        feedSource = dataManager.save(feedSource);

        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(office);
        digest = dataManager.save(digest);

        DigestItem item = dataManager.create(DigestItem.class);
        item.setDigest(digest);
        item.setTitle("Synthetic item");
        item = dataManager.save(item);

        UUID feedId = feedSource.getId();
        UUID itemId = item.getId();
        UUID digestId = digest.getId();

        OfficeFeedSource reloadedFeed = dataManager.load(OfficeFeedSource.class).id(feedId).one();
        assertThat(reloadedFeed.getActive()).isTrue();
        assertThat(reloadedFeed.getKind()).isEqualTo(OfficeFeedSourceKind.RSS);

        Digest reloadedDigest = dataManager.load(Digest.class).id(digestId).one();
        assertThat(reloadedDigest.getProcessKey()).isEqualTo(DigestCycleProcess.PROCESS_KEY);
        assertThat(reloadedDigest.getStatus()).isEqualTo(DigestStatus.COLLECTING);

        DigestItem reloadedItem = dataManager.load(DigestItem.class).id(itemId).one();
        assertThat(reloadedItem.getSelected()).isFalse();
    }

    @Test
    void duplicateOfficeUrlRejected() {
        EditorialOffice office = createOffice("digest-unique-url");
        String url = "https://example.test/unique-" + System.nanoTime();

        OfficeFeedSource first = dataManager.create(OfficeFeedSource.class);
        first.setOffice(office);
        first.setUrl(url);
        dataManager.save(first);

        OfficeFeedSource duplicate = dataManager.create(OfficeFeedSource.class);
        duplicate.setOffice(office);
        duplicate.setUrl(url);

        assertThatThrownBy(() -> dataManager.save(duplicate))
                .isInstanceOf(RuntimeException.class)
                .matches(ex -> isUniqueViolation(ex, IDX_UNQ_OFFICE_URL));
    }

    @Test
    void deletingDigestCascadesToItems() {
        EditorialOffice office = createOffice("digest-cascade-items");
        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(office);
        digest = dataManager.save(digest);

        DigestItem item = dataManager.create(DigestItem.class);
        item.setDigest(digest);
        item.setTitle("To cascade");
        item = dataManager.save(item);
        UUID itemId = item.getId();

        dataManager.remove(digest);

        assertThat(dataManager.load(DigestItem.class).id(itemId).optional()).isEmpty();
    }

    @Test
    void deletingOfficeCascadesFeedSourcesAndDigests() {
        EditorialOffice office = createOffice("digest-cascade-office");
        OfficeFeedSource feedSource = dataManager.create(OfficeFeedSource.class);
        feedSource.setOffice(office);
        feedSource.setUrl("https://example.test/office-cascade-" + System.nanoTime());
        feedSource = dataManager.save(feedSource);

        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(office);
        digest = dataManager.save(digest);

        DigestItem item = dataManager.create(DigestItem.class);
        item.setDigest(digest);
        item.setTitle("Office cascade item");
        item = dataManager.save(item);

        UUID feedId = feedSource.getId();
        UUID digestId = digest.getId();
        UUID itemId = item.getId();
        UUID officeId = office.getId();
        officesToRemove.remove(officeId);

        dataManager.remove(office);

        assertThat(dataManager.load(OfficeFeedSource.class).id(feedId).optional()).isEmpty();
        assertThat(dataManager.load(Digest.class).id(digestId).optional()).isEmpty();
        assertThat(dataManager.load(DigestItem.class).id(itemId).optional()).isEmpty();
    }

    @Test
    void deletingFeedSourceSetsNullOnItemButKeepsSourceUrl() {
        EditorialOffice office = createOffice("digest-set-null-fk");
        OfficeFeedSource feedSource = dataManager.create(OfficeFeedSource.class);
        feedSource.setOffice(office);
        feedSource.setUrl("https://example.test/set-null-" + System.nanoTime());
        feedSource = dataManager.save(feedSource);

        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(office);
        digest = dataManager.save(digest);

        String preservedUrl = "https://article.example.test/item-" + System.nanoTime();
        DigestItem item = dataManager.create(DigestItem.class);
        item.setDigest(digest);
        item.setFeedSource(feedSource);
        item.setSourceUrl(preservedUrl);
        item.setTitle("Linked item");
        item = dataManager.save(item);
        UUID itemId = item.getId();

        dataManager.remove(feedSource);

        DigestItem reloaded = dataManager.load(DigestItem.class).id(itemId).one();
        assertThat(reloaded.getFeedSource()).isNull();
        assertThat(reloaded.getSourceUrl()).isEqualTo(preservedUrl);
    }

    private static boolean isUniqueViolation(Throwable thrown, String constraintName) {
        Throwable current = thrown;
        while (current != null) {
            if (current instanceof UniqueConstraintViolationException violation) {
                return constraintName.equals(violation.getConstraintName());
            }
            current = current.getCause();
        }
        return false;
    }

    private EditorialOffice createOffice(String slugSuffix) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Digest IT " + slugSuffix);
        office.setSlug("digest-it-" + slugSuffix + "-" + System.nanoTime());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office = dataManager.save(office);
        officesToRemove.add(office.getId());
        return office;
    }
}
