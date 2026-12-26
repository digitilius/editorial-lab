// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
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
class ArticlePublicationPersistenceTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Article article;

    @AfterEach
    void cleanup() {
        if (office != null) {
            UUID officeId = office.getId();
            removeAll(ArticlePublication.class, "editlab_ArticlePublication", officeId);
            removeAll(Article.class, "editlab_Article", officeId);
            removeAll(PublicationTarget.class, "editlab_PublicationTarget", officeId);
            removeAll(Membership.class, "editlab_Membership", officeId);
            removeEntity(office);
            office = null;
        }
    }

    @Test
    void saveLoadJsonAndCascade() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Publication office");
        office.setSlug("pub-" + System.nanoTime());
        office = dataManager.save(office);

        Membership editor = dataManager.create(Membership.class);
        editor.setUser(admin);
        editor.setOffice(office);
        editor.setRole(MembershipRole.EDITOR);
        editor.setActive(true);
        editor = dataManager.save(editor);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Pub article");
        article.setState(ArticleState.DRAFT);
        article.setAuthor(editor);
        article = dataManager.save(article);

        ArticlePublication publication = dataManager.create(ArticlePublication.class);
        publication.setOffice(office);
        publication.setArticle(article);
        publication.setCategoriesJson("[\"a\",\"b\",\"c\"]");
        publication.setTagsJson("[\"t1\",\"t2\"]");
        publication.setAiDisclosure(false);
        ArticlePublication saved = dataManager.save(publication);

        ArticlePublication loaded = dataManager.load(ArticlePublication.class).id(saved.getId()).one();
        assertThat(loaded.getCategoriesJson()).contains("a");
        assertThat(loaded.getArticle().getId()).isEqualTo(article.getId());

        removeEntity(article);
        assertThat(dataManager.load(ArticlePublication.class).id(saved.getId()).optional()).isEmpty();
    }

    @Test
    void externalIdAndTargetReferencePersist() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Publication FK office");
        office.setSlug("pub-fk-" + System.nanoTime());
        office = dataManager.save(office);

        Membership editor = dataManager.create(Membership.class);
        editor.setUser(admin);
        editor.setOffice(office);
        editor.setRole(MembershipRole.EDITOR);
        editor.setActive(true);
        editor = dataManager.save(editor);

        PublicationTarget target = dataManager.create(PublicationTarget.class);
        target.setOffice(office);
        target.setAdapterType("wordpress");
        target.setTargetKey("main");
        target.setEndpoint("https://example.com");
        target.setActive(true);
        target = dataManager.save(target);

        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Pub FK article");
        article.setState(ArticleState.DRAFT);
        article.setAuthor(editor);
        article = dataManager.save(article);

        ArticlePublication publication = dataManager.create(ArticlePublication.class);
        publication.setOffice(office);
        publication.setArticle(article);
        publication.setTargetId(target.getId());
        publication.setExternalId("remote-post-99");
        publication.setExternalUrl("https://example.com/posts/99");
        ArticlePublication saved = dataManager.save(publication);

        ArticlePublication loaded = dataManager.load(ArticlePublication.class).id(saved.getId()).one();
        assertThat(loaded.getTargetId()).isEqualTo(target.getId());
        assertThat(loaded.getExternalId()).isEqualTo("remote-post-99");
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
}