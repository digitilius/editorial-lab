// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.security.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for the step 1.2 entities: tables, references and audit attributes.
 */
@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
public class Step12EntitiesTest {

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    EditorialOffice office;
    Membership membership;
    Dictionary dictionary;
    DictionaryEntry dictionaryEntry;
    OfficeSettings officeSettings;
    MaterialProfile materialProfile;

    @Test
    void savesAndLoadsStep12Entities() {
        User admin = (User) userRepository.loadUserByUsername("admin");

        office = dataManager.create(EditorialOffice.class);
        office.setName("Test office");
        office.setSlug("test-office-" + System.nanoTime());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.EDITOR);
        membership.setActive(true);
        membership = dataManager.save(membership);

        dictionary = dataManager.create(Dictionary.class);
        dictionary.setOffice(office);
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary.setName("Glossary");
        dictionary = dataManager.save(dictionary);

        dictionaryEntry = dataManager.create(DictionaryEntry.class);
        dictionaryEntry.setOffice(office);
        dictionaryEntry.setDictionary(dictionary);
        dictionaryEntry.setTerm("term");
        dictionaryEntry.setSeverity(FindingSeverity.ADVISORY);
        dictionaryEntry = dataManager.save(dictionaryEntry);

        officeSettings = dataManager.create(OfficeSettings.class);
        officeSettings.setOffice(office);
        officeSettings.setGlossary(dictionary);
        officeSettings.setEnabledChecks("typography,style");
        officeSettings = dataManager.save(officeSettings);

        materialProfile = dataManager.create(MaterialProfile.class);
        materialProfile.setOffice(office);
        materialProfile.setName("News");
        materialProfile = dataManager.save(materialProfile);

        EditorialOffice loadedOffice = dataManager.load(EditorialOffice.class).id(office.getId()).one();
        Membership loadedMembership = dataManager.load(Membership.class).id(membership.getId()).one();
        Dictionary loadedDictionary = dataManager.load(Dictionary.class).id(dictionary.getId()).one();
        DictionaryEntry loadedEntry = dataManager.load(DictionaryEntry.class).id(dictionaryEntry.getId()).one();
        OfficeSettings loadedSettings = dataManager.load(OfficeSettings.class).id(officeSettings.getId()).one();
        MaterialProfile loadedProfile = dataManager.load(MaterialProfile.class).id(materialProfile.getId()).one();

        assertThat(loadedOffice.getSlug()).isEqualTo(office.getSlug());
        assertThat(loadedOffice.getCreatedBy()).isEqualTo("admin");
        assertThat(loadedMembership.getUser().getUsername()).isEqualTo("admin");
        assertThat(loadedMembership.getOffice().getId()).isEqualTo(office.getId());
        assertThat(loadedDictionary.getKind()).isEqualTo(DictionaryKind.GLOSSARY);
        assertThat(loadedEntry.getSeverity()).isEqualTo(FindingSeverity.ADVISORY);
        assertThat(loadedEntry.getDictionary().getId()).isEqualTo(dictionary.getId());
        assertThat(loadedSettings.getOffice().getId()).isEqualTo(office.getId());
        assertThat(loadedSettings.getLlmTraceEnabled()).isFalse();
        assertThat(loadedProfile.getName()).isEqualTo("News");
    }

    @AfterEach
    void tearDown() {
        remove(materialProfile);
        remove(officeSettings);
        remove(dictionaryEntry);
        remove(dictionary);
        remove(membership);
        remove(office);
    }

    private void remove(Object entity) {
        if (entity != null) {
            dataManager.remove(entity);
        }
    }
}
