// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class Step320StyleguideEntityTest {

    @Autowired
    DataManager dataManager;

    private final List<EditorialOffice> offices = new ArrayList<>();
    private final List<Styleguide> styleguides = new ArrayList<>();
    private final List<OfficeSettings> settingsRows = new ArrayList<>();

    @Test
    void persistsGlobalAndOfficeScopedStyleguides() {
        Styleguide global = dataManager.create(Styleguide.class);
        global.setName("Global guide");
        global.setContent("## Rule\nBe concise.");
        assertThat(global.getActive()).isTrue();
        global = dataManager.save(global);
        styleguides.add(global);

        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Styleguide office");
        office.setSlug("sg-office-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        Styleguide scoped = dataManager.create(Styleguide.class);
        scoped.setOffice(office);
        scoped.setName("Office guide");
        scoped.setContent("Office tone");
        scoped = dataManager.save(scoped);
        styleguides.add(scoped);

        Styleguide reloadedGlobal = dataManager.load(Styleguide.class).id(global.getId()).one();
        assertThat(reloadedGlobal.getOffice()).isNull();
        assertThat(reloadedGlobal.getContent()).contains("Be concise");

        Styleguide reloadedScoped = dataManager.load(Styleguide.class).id(scoped.getId()).one();
        assertThat(reloadedScoped.getOffice().getId()).isEqualTo(office.getId());
    }

    @Test
    void officeSettingsManyToManyAttachAndActiveNullMeansTrue() {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Attach office");
        office.setSlug("sg-attach-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        Styleguide guide = dataManager.create(Styleguide.class);
        guide.setName("Attached");
        guide.setContent("Attached body");
        guide.setActive(null);
        guide = dataManager.save(guide);
        styleguides.add(guide);

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setStyleguides(new ArrayList<>(List.of(guide)));
        settings = dataManager.save(settings);
        settingsRows.add(settings);

        OfficeSettings loaded = dataManager.load(OfficeSettings.class)
                .id(settings.getId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("styleguides", FetchPlan.BASE))
                .one();
        assertThat(loaded.getStyleguides()).hasSize(1);
        assertThat(loaded.getStyleguides().getFirst().getName()).isEqualTo("Attached");
        assertThat(guide.getActive()).isTrue();
    }

    @AfterEach
    void tearDown() {
        settingsRows.forEach(s -> dataManager.load(OfficeSettings.class).id(s.getId()).optional().ifPresent(row ->
                dataManager.save(new SaveContext().removing(row).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        settingsRows.clear();
        styleguides.forEach(sg -> dataManager.load(Styleguide.class).id(sg.getId()).optional().ifPresent(row ->
                dataManager.save(new SaveContext().removing(row).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        styleguides.clear();
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        offices.forEach(office -> dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(o ->
                dataManager.save(new SaveContext().removing(o).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        offices.clear();
    }
}