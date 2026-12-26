// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DigestPeriodResolverTest {

    @Autowired
    DigestPeriodResolver resolver;

    @Autowired
    DataManager dataManager;

    private final List<UUID> officesToRemove = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID officeId : officesToRemove) {
            dataManager.load(EditorialOffice.class).id(officeId).optional().ifPresent(dataManager::remove);
        }
        officesToRemove.clear();
    }

    @Test
    void usesPreviousCompletedPeriodEndAsStart() {
        EditorialOffice office = createOffice();
        OffsetDateTime previousEnd = OffsetDateTime.parse("2024-11-30T12:00:00Z");
        Digest completed = dataManager.create(Digest.class);
        completed.setOffice(office);
        completed.setStatus(DigestStatus.COMPLETED);
        completed.setPeriodStart(previousEnd.minusDays(7));
        completed.setPeriodEnd(previousEnd);
        dataManager.save(completed);

        Digest collecting = dataManager.create(Digest.class);
        collecting.setOffice(office);
        collecting.setStatus(DigestStatus.COLLECTING);
        dataManager.save(collecting);

        var period = resolver.resolve(collecting);
        assertThat(period.periodStart()).isEqualTo(previousEnd);
        assertThat(period.persistStart()).isTrue();
        assertThat(period.persistEnd()).isTrue();
    }

    @Test
    void preservesExplicitPeriod() {
        EditorialOffice office = createOffice();
        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(office);
        OffsetDateTime start = OffsetDateTime.parse("2024-10-01T00:00:00Z");
        OffsetDateTime end = OffsetDateTime.parse("2024-10-31T23:59:59Z");
        digest.setPeriodStart(start);
        digest.setPeriodEnd(end);
        dataManager.save(digest);

        var period = resolver.resolve(digest);
        assertThat(period.periodStart()).isEqualTo(start);
        assertThat(period.periodEnd()).isEqualTo(end);
        assertThat(period.persistStart()).isFalse();
        assertThat(period.persistEnd()).isFalse();
    }

    private EditorialOffice createOffice() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Period resolver office");
        office.setSlug("period-" + System.nanoTime());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office = dataManager.save(office);
        officesToRemove.add(office.getId());
        return office;
    }
}