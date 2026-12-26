// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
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
class PublicationTargetPersistenceTest {

    @Autowired
    DataManager dataManager;

    EditorialOffice office;

    @AfterEach
    void cleanup() {
        if (office != null) {
            UUID officeId = office.getId();
            dataManager.load(PublicationTarget.class)
                    .query("select t from editlab_PublicationTarget t where t.office.id = :officeId")
                    .parameter("officeId", officeId)
                    .list()
                    .forEach(dataManager::remove);
            dataManager.remove(office);
            office = null;
        }
    }

    @Test
    void saveAndLoad() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Target office");
        office.setSlug("target-" + System.nanoTime());
        office = dataManager.save(office);

        PublicationTarget target = dataManager.create(PublicationTarget.class);
        target.setOffice(office);
        target.setAdapterType("wordpress");
        target.setTargetKey("main");
        target.setEndpoint("https://example.com");
        target.setActive(true);
        PublicationTarget saved = dataManager.save(target);

        PublicationTarget loaded = dataManager.load(PublicationTarget.class).id(saved.getId()).one();
        assertThat(loaded.getTargetKey()).isEqualTo("main");
        assertThat(loaded.getActive()).isTrue();
    }
}