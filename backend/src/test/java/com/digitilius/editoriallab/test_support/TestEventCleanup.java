// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserKind;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Removes {@link Event} and {@link WorkAction} rows that block test teardown of offices, articles, and memberships.
 */
public final class TestEventCleanup {

    private TestEventCleanup() {
    }

    public static void deleteForOfficeIds(DataManager dataManager, Collection<UUID> officeIds) {
        if (officeIds.isEmpty()) {
            return;
        }
        List<WorkAction> actions = dataManager.load(WorkAction.class)
                .query("select e from editlab_WorkAction e where e.office.id in :officeIds")
                .parameter("officeIds", officeIds)
                .list();
        if (!actions.isEmpty()) {
            dataManager.save(new SaveContext()
                    .removing(actions)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        }
        List<Event> events = dataManager.load(Event.class)
                .query("select e from editlab_Event e where e.office.id in :officeIds")
                .parameter("officeIds", officeIds)
                .list();
        if (events.isEmpty()) {
            return;
        }
        dataManager.save(new SaveContext()
                .removing(events)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    public static void deleteForOffices(DataManager dataManager, Iterable<EditorialOffice> offices) {
        List<UUID> ids = new ArrayList<>();
        for (EditorialOffice office : offices) {
            if (office != null && office.getId() != null) {
                ids.add(office.getId());
            }
        }
        deleteForOfficeIds(dataManager, ids);
    }

    /**
     * Collects {@link EditorialOffice} instances from a heterogeneous teardown list.
     */
    public static void deleteForOfficeObjects(DataManager dataManager, Iterable<?> entities) {
        List<UUID> ids = new ArrayList<>();
        for (Object entity : entities) {
            if (entity instanceof EditorialOffice office && office.getId() != null) {
                ids.add(office.getId());
            }
        }
        deleteForOfficeIds(dataManager, ids);
    }

    /**
     * Deletes events and office-owned rows that block {@link EditorialOffice} removal.
     */
    public static void prepareOfficeTeardown(DataManager dataManager, Iterable<EditorialOffice> offices) {
        List<UUID> officeIds = collectOfficeIds(offices);
        deleteForOfficeIds(dataManager, officeIds);
        deleteOfficeScopedEntities(dataManager, officeIds);
    }

    public static void prepareOfficeTeardownFromObjects(DataManager dataManager, Iterable<?> entities) {
        List<UUID> officeIds = new ArrayList<>();
        for (Object entity : entities) {
            if (entity instanceof EditorialOffice office && office.getId() != null) {
                officeIds.add(office.getId());
            }
        }
        deleteForOfficeIds(dataManager, officeIds);
        deleteOfficeScopedEntities(dataManager, officeIds);
    }

    public static void deleteOfficeScopedEntities(DataManager dataManager, Collection<UUID> officeIds) {
        if (officeIds.isEmpty()) {
            return;
        }
        List<Object> toRemove = new ArrayList<>();
        for (UUID officeId : officeIds) {
            toRemove.addAll(dataManager.load(DictionaryEntry.class)
                    .query("select e from editlab_DictionaryEntry e where e.office.id = :officeId")
                    .parameter("officeId", officeId)
                    .list());
            toRemove.addAll(dataManager.load(Dictionary.class)
                    .query("select d from editlab_Dictionary d where d.office.id = :officeId")
                    .parameter("officeId", officeId)
                    .list());
            toRemove.addAll(dataManager.load(OfficeSettings.class)
                    .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                    .parameter("officeId", officeId)
                    .list());
        }
        if (toRemove.isEmpty()) {
            return;
        }
        dataManager.save(new SaveContext()
                .removing(toRemove)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    /**
     * Removes memberships of the given offices that were not tracked by the test (the system agent
     * membership created by the writer process start) together with their agent users. Call after the
     * tracked entities, including articles, have been removed and before offices are removed.
     */
    public static void deleteLeftoverOfficeMemberships(DataManager dataManager, Iterable<?> entities) {
        List<UUID> officeIds = new ArrayList<>();
        for (Object entity : entities) {
            if (entity instanceof EditorialOffice office && office.getId() != null) {
                officeIds.add(office.getId());
            }
        }
        if (officeIds.isEmpty()) {
            return;
        }
        List<Membership> memberships = dataManager.load(Membership.class)
                .query("select m from editlab_Membership m where m.office.id in :officeIds")
                .parameter("officeIds", officeIds)
                .fetchPlan(builder -> builder.addFetchPlan(io.jmix.core.FetchPlan.BASE).add("user", io.jmix.core.FetchPlan.BASE))
                .list();
        if (memberships.isEmpty()) {
            return;
        }
        List<Object> toRemove = new ArrayList<>(memberships);
        for (Membership membership : memberships) {
            User user = membership.getUser();
            if (user != null && user.getKind() == UserKind.AGENT) {
                toRemove.add(user);
            }
        }
        dataManager.save(new SaveContext()
                .removing(toRemove)
                .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
    }

    private static List<UUID> collectOfficeIds(Iterable<EditorialOffice> offices) {
        List<UUID> ids = new ArrayList<>();
        for (EditorialOffice office : offices) {
            if (office != null && office.getId() != null) {
                ids.add(office.getId());
            }
        }
        return ids;
    }
}