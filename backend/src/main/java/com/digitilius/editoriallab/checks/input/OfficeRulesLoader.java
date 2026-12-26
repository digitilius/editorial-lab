// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.checks.model.PendingGlossaryEntrySnapshot;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.MemoryDecision;
import com.digitilius.editoriallab.entity.MemoryScope;
import com.digitilius.editoriallab.entity.OfficeSettings;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_OfficeRulesLoader")
public class OfficeRulesLoader {

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;

    public OfficeRulesLoader(DataManager dataManager, SystemAuthenticator systemAuthenticator) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
    }

    @Transactional(readOnly = true)
    public OfficeRules load(UUID officeId, UUID articleId) {
        OfficeSettings settings = systemAuthenticator.withSystem(() -> dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("styleguide", FetchPlan.BASE)
                        .add("glossary", FetchPlan.BASE)
                        .add("dictionaries", FetchPlan.BASE))
                .optional()
                .orElse(null));

        String typographyRules = settings != null ? settings.getTypographyRules() : null;
        List<DictionarySnapshot> dictionaries =
                systemAuthenticator.withSystem(() -> loadDictionarySnapshots(settings, officeId));
        Set<String> suppressedFingerprints = loadSuppressedFingerprints(officeId, articleId);
        List<PendingGlossaryEntrySnapshot> pendingGlossary = loadPendingGlossaryEntries(settings, officeId);
        return new OfficeRules(typographyRules, dictionaries, suppressedFingerprints, pendingGlossary);
    }

    private List<DictionarySnapshot> loadDictionarySnapshots(OfficeSettings settings, UUID officeId) {
        LinkedHashSet<UUID> dictionaryIds = new LinkedHashSet<>();
        List<Dictionary> ordered = new ArrayList<>();

        if (settings != null && settings.getStyleguide() != null) {
            addDictionary(ordered, dictionaryIds, settings.getStyleguide());
        }
        if (settings != null && settings.getDictionaries() != null) {
            List<Dictionary> attached = new ArrayList<>(settings.getDictionaries());
            attached.sort(Comparator.comparing(Dictionary::getName, Comparator.nullsLast(String::compareToIgnoreCase))
                    .thenComparing(Dictionary::getId));
            for (Dictionary dictionary : attached) {
                addDictionary(ordered, dictionaryIds, dictionary);
            }
        }
        if (settings != null && settings.getGlossary() != null) {
            addDictionary(ordered, dictionaryIds, settings.getGlossary());
        }

        List<Dictionary> stopwords = dataManager.load(Dictionary.class)
                .query("select d from editlab_Dictionary d where d.office.id = :officeId and d.kind = :kind")
                .parameter("officeId", officeId)
                .parameter("kind", DictionaryKind.STOPWORDS.getId())
                .list();
        stopwords.sort(Comparator.comparing(Dictionary::getName, Comparator.nullsLast(String::compareToIgnoreCase))
                .thenComparing(Dictionary::getId));
        for (Dictionary dictionary : stopwords) {
            addDictionary(ordered, dictionaryIds, dictionary);
        }

        List<DictionarySnapshot> snapshots = new ArrayList<>();
        for (Dictionary dictionary : ordered) {
            snapshots.add(snapshotForDictionary(dictionary));
        }
        return List.copyOf(snapshots);
    }

    private static void addDictionary(List<Dictionary> ordered, LinkedHashSet<UUID> ids, Dictionary dictionary) {
        if (dictionary == null || dictionary.getId() == null || ids.contains(dictionary.getId())) {
            return;
        }
        ids.add(dictionary.getId());
        ordered.add(dictionary);
    }

    private DictionarySnapshot snapshotForDictionary(Dictionary dictionary) {
        String approved = DictionaryEntryStatus.APPROVED.getId();
        List<DictionaryEntry> entries = dataManager.load(DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e where e.dictionary.id = :dictionaryId "
                        + "and (e.status is null or e.status = :approved) order by e.term")
                .parameter("dictionaryId", dictionary.getId())
                .parameter("approved", approved)
                .list();
        List<DictionaryEntrySnapshot> entrySnapshots = entries.stream()
                .map(e -> new DictionaryEntrySnapshot(
                        e.getTerm(),
                        e.getVariants(),
                        e.getPreferred(),
                        e.getRule(),
                        e.getComment(),
                        e.getSeverity()))
                .toList();
        return new DictionarySnapshot(
                dictionary.getKind(), dictionary.getId(), dictionary.getName(), entrySnapshots);
    }

    private List<PendingGlossaryEntrySnapshot> loadPendingGlossaryEntries(OfficeSettings settings, UUID officeId) {
        LinkedHashSet<UUID> glossaryDictionaryIds = new LinkedHashSet<>();
        if (settings != null && settings.getGlossary() != null && settings.getGlossary().getId() != null) {
            glossaryDictionaryIds.add(settings.getGlossary().getId());
        }
        if (settings != null && settings.getDictionaries() != null) {
            for (Dictionary dictionary : settings.getDictionaries()) {
                if (dictionary != null
                        && dictionary.getKind() == DictionaryKind.GLOSSARY
                        && dictionary.getId() != null) {
                    glossaryDictionaryIds.add(dictionary.getId());
                }
            }
        }
        if (glossaryDictionaryIds.isEmpty()) {
            return List.of();
        }
        String pending = DictionaryEntryStatus.PENDING_REVIEW.getId();
        List<DictionaryEntry> entries = dataManager.load(DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e where e.dictionary.id in :dictionaryIds "
                        + "and e.status = :pending order by e.term")
                .parameter("dictionaryIds", glossaryDictionaryIds)
                .parameter("pending", pending)
                .list();
        return entries.stream()
                .map(e -> new PendingGlossaryEntrySnapshot(
                        e.getId(), e.getTerm(), e.getVariants(), e.getPreferred(), e.getRule()))
                .toList();
    }

    private Set<String> loadSuppressedFingerprints(UUID officeId, UUID articleId) {
        List<String> fingerprints = dataManager.loadValue(
                        "select em.fingerprint from editlab_EditorialMemory em "
                                + "left join em.sourceFinding sf "
                                + "left join sf.article a "
                                + "where em.office.id = :officeId "
                                + "and em.decision = :decision "
                                + "and (em.scope = :officeScope or (em.scope = :articleScope and a.id = :articleId))",
                        String.class)
                .parameter("officeId", officeId)
                .parameter("decision", MemoryDecision.DO_NOT_SHOW.getId())
                .parameter("officeScope", MemoryScope.OFFICE.getId())
                .parameter("articleScope", MemoryScope.ARTICLE.getId())
                .parameter("articleId", articleId)
                .list();
        return Set.copyOf(new HashSet<>(fingerprints));
    }
}