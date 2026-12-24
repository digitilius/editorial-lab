// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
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
class OfficeStyleguideServiceTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    OfficeStyleguideService officeStyleguideService;

    private final List<EditorialOffice> offices = new ArrayList<>();

    @Test
    void rendersAttachedActiveGuidesOrderedAndSkipsBlank() {
        EditorialOffice office = saveOffice("sg-svc-" + System.nanoTime());
        Styleguide alpha = saveGuide("Alpha", "Alpha text", true, null);
        Styleguide beta = saveGuide("Beta", "   ", true, null);
        Styleguide inactive = saveGuide("Inactive", "hidden", false, null);
        attach(office, alpha, inactive);

        String block = officeStyleguideService.renderPromptBlock(office.getId());
        assertThat(block).contains("## Alpha").contains("Alpha text");
        assertThat(block).doesNotContain("Beta").doesNotContain("Inactive");

        String suffix = officeStyleguideService.renderCheckSuffix(office.getId());
        assertThat(suffix).startsWith(OfficeStyleguideService.CHECK_SUFFIX_HEADER);
        assertThat(suffix).contains("## Alpha");
    }

    @Test
    void includesOfficeSpecificGuidesAndExcludesUnattachedAndInactiveOnes() {
        EditorialOffice office = saveOffice("sg-mixed-" + System.nanoTime());
        EditorialOffice otherOffice = saveOffice("sg-other-" + System.nanoTime());
        Styleguide shared = saveGuide("Shared guide", "SHARED_MARKER", true, null);
        Styleguide own = saveGuide("Own guide", "OWN_MARKER", true, office);
        Styleguide inactiveOwn = saveGuide("Inactive own", "INACTIVE_MARKER", false, office);
        saveGuide("Unattached shared", "UNATTACHED_SHARED_MARKER", true, null);
        saveGuide("Unattached own", "UNATTACHED_OWN_MARKER", true, office);
        Styleguide otherOffices = saveGuide("Other office", "OTHER_MARKER", true, otherOffice);
        attach(office, shared, own, inactiveOwn);
        attach(otherOffice, otherOffices);

        String block = officeStyleguideService.renderPromptBlock(office.getId());
        assertThat(block).contains("SHARED_MARKER").contains("OWN_MARKER");
        assertThat(block)
                .doesNotContain("INACTIVE_MARKER")
                .doesNotContain("UNATTACHED_SHARED_MARKER")
                .doesNotContain("UNATTACHED_OWN_MARKER")
                .doesNotContain("OTHER_MARKER");

        String suffix = officeStyleguideService.renderCheckSuffix(office.getId());
        assertThat(suffix).contains("SHARED_MARKER").contains("OWN_MARKER").doesNotContain("INACTIVE_MARKER");
    }

    @Test
    void noneAttachedReturnsEmptyStrings() {
        EditorialOffice office = saveOffice("sg-empty-" + System.nanoTime());
        assertThat(officeStyleguideService.renderPromptBlock(office.getId())).isEmpty();
        assertThat(officeStyleguideService.renderCheckSuffix(office.getId())).isEmpty();
        assertThat(officeStyleguideService.findActiveAttached(office.getId())).isEmpty();
    }

    @Test
    void ordersByNameThenId() {
        EditorialOffice office = saveOffice("sg-order-" + System.nanoTime());
        Styleguide zulu = saveGuide("Zulu", "z", true, null);
        Styleguide alpha = saveGuide("Alpha", "a", true, null);
        attach(office, zulu, alpha);

        List<Styleguide> list = officeStyleguideService.findActiveAttached(office.getId());
        assertThat(list).extracting(Styleguide::getName).containsExactly("Alpha", "Zulu");
    }

    private EditorialOffice saveOffice(String slug) {
        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName("Office " + slug);
        office.setSlug(slug);
        office = dataManager.save(office);
        offices.add(office);
        return office;
    }

    private Styleguide saveGuide(String name, String content, boolean active, EditorialOffice office) {
        Styleguide guide = dataManager.create(Styleguide.class);
        guide.setName(name);
        guide.setContent(content);
        guide.setActive(active);
        guide.setOffice(office);
        return dataManager.save(guide);
    }

    private void attach(EditorialOffice office, Styleguide... guides) {
        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setStyleguides(new ArrayList<>(List.of(guides)));
        dataManager.save(settings);
    }

    @AfterEach
    void tearDown() {
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        offices.forEach(office -> dataManager.load(EditorialOffice.class).id(office.getId()).optional().ifPresent(o ->
                dataManager.save(new SaveContext().removing(o).setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true))));
        offices.clear();
    }
}