// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.process.worker.ExternalJobPermanentFailureException;
import com.digitilius.editoriallab.publication.adapter.PublicationAdapterRegistry;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class PublicationTargetResolverTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    PublicationTargetResolver resolver;

    @Autowired
    PublicationAdapterRegistry adapterRegistry;

    EditorialOffice office;
    PublicationTarget activeTarget;
    PublicationTarget inactiveTarget;

    @BeforeEach
    void setUp() {
        office = dataManager.create(EditorialOffice.class);
        office.setName("Resolver office");
        office.setSlug("resolver-" + System.nanoTime());
        office = dataManager.save(office);

        activeTarget = saveTarget("main", true);
        inactiveTarget = saveTarget("legacy", false);
    }

    @AfterEach
    void tearDown() {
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
    void resolvesByTargetKey() throws Exception {
        PublicationTargetResolver.Resolution resolution =
                resolver.resolve(office.getId(), "main", null);
        assertThat(resolution).isInstanceOf(PublicationTargetResolver.Resolution.Use.class);
    }

    @Test
    void inactiveTargetIsManual() throws Exception {
        PublicationTargetResolver.Resolution resolution =
                resolver.resolve(office.getId(), "legacy", null);
        assertThat(resolution).isInstanceOf(PublicationTargetResolver.Resolution.Manual.class);
    }

    @Test
    void ambiguousActiveTargetsIsPermanent() {
        PublicationTarget second = saveTarget("second", true);
        try {
            assertThatThrownBy(() -> resolver.resolve(office.getId(), null, null))
                    .isInstanceOf(ExternalJobPermanentFailureException.class);
        } finally {
            dataManager.remove(second);
        }
    }

    @Test
    void unknownAdapterTypeIsPermanent() {
        PublicationTarget bad = dataManager.create(PublicationTarget.class);
        bad.setOffice(office);
        bad.setAdapterType("unknown-channel");
        bad.setTargetKey("x");
        bad.setEndpoint("https://example.com");
        bad.setActive(true);
        bad = dataManager.save(bad);
        try {
            assertThatThrownBy(() -> resolver.resolve(office.getId(), "x", null))
                    .isInstanceOf(ExternalJobPermanentFailureException.class);
        } finally {
            dataManager.remove(bad);
        }
    }

    private PublicationTarget saveTarget(String key, boolean active) {
        PublicationTarget target = dataManager.create(PublicationTarget.class);
        target.setOffice(office);
        target.setAdapterType("wordpress");
        target.setTargetKey(key);
        target.setEndpoint("https://example.com");
        target.setActive(active);
        return dataManager.save(target);
    }
}