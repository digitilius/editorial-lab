// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import io.jmix.core.security.UserRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class ReleaseDecisionPersistenceTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Article article;
    TextVersion version;
    Membership editor;

    @AfterEach
    void cleanup() {
        if (office != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(office));
            UUID officeId = office.getId();
            removeAll(ReleaseDecision.class, "editlab_ReleaseDecision", officeId);
            dataManager.load(Article.class).id(article.getId()).optional().ifPresent(loaded -> {
                loaded.setCurrentVersion(null);
                dataManager.save(loaded);
            });
            removeAll(TextVersion.class, "editlab_TextVersion", officeId);
            removeAll(Article.class, "editlab_Article", officeId);
            removeAll(Membership.class, "editlab_Membership", officeId);
            removeEntity(office);
            office = null;
        }
    }

    private void removeEntity(Object entity) {
        dataManager.save(new SaveContext()
                .removing(entity)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    private <T> void removeAll(Class<T> type, String entityName, UUID officeId) {
        dataManager.load(type)
                .query("select e from " + entityName + " e where e.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(this::removeEntity);
    }

    @Test
    void saveAndLoadForeignKeys() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Release office");
        office.setSlug("release-" + System.nanoTime());
        office = dataManager.save(office);

        editor = dataManager.create(Membership.class);
        editor.setUser(admin);
        editor.setOffice(office);
        editor.setRole(MembershipRole.EDITOR);
        editor = dataManager.save(editor);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Release article");
        article.setAuthor(editor);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(office);
        version.setNumber(1);
        version.setReason(VersionReason.MANUAL);
        version.setDocument("{}");
        version.setPlainText("text");
        version.setCommittedBy(editor);
        version.setHash("a".repeat(64));
        version = dataManager.save(version);

        article.setCurrentVersion(version);
        article = dataManager.save(article);

        ReleaseDecision decision = dataManager.create(ReleaseDecision.class);
        decision.setArticle(article);
        decision.setOffice(office);
        decision.setDecidedBy(editor);
        decision.setDecidedAt(OffsetDateTime.now());
        decision.setTextVersion(version);
        decision.setComment("ok");
        ReleaseDecision saved = dataManager.save(decision);

        ReleaseDecision loaded = dataManager.load(ReleaseDecision.class).id(saved.getId()).one();
        assertThat(loaded.getArticle().getId()).isEqualTo(article.getId());
        assertThat(loaded.getOffice().getId()).isEqualTo(office.getId());
        assertThat(loaded.getDecidedBy().getId()).isEqualTo(editor.getId());
        assertThat(loaded.getTextVersion().getId()).isEqualTo(version.getId());
        assertThat(loaded.getComment()).isEqualTo("ok");
    }
}
