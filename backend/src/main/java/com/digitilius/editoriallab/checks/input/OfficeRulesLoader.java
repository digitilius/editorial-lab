// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.model.DictionaryEntrySnapshot;
import com.digitilius.editoriallab.checks.model.DictionarySnapshot;
import com.digitilius.editoriallab.checks.model.OfficeRules;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.MemoryDecision;
import com.digitilius.editoriallab.entity.MemoryScope;
import com.digitilius.editoriallab.entity.OfficeSettings;
import io.jmix.core.DataManager;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service("editlab_OfficeRulesLoader")
public class OfficeRulesLoader {

    private final DataManager dataManager;

    public OfficeRulesLoader(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    @Transactional(readOnly = true)
    public OfficeRules load(UUID officeId, UUID articleId) {
        OfficeSettings settings = dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .optional()
                .orElse(null);

        String typographyRules = settings != null ? settings.getTypographyRules() : null;
        List<DictionarySnapshot> dictionaries = loadDictionarySnapshots(settings, officeId);
        Set<String> suppressedFingerprints = loadSuppressedFingerprints(officeId, articleId);
        return new OfficeRules(typographyRules, dictionaries, suppressedFingerprints);
    }

    private List<DictionarySnapshot> loadDictionarySnapshots(OfficeSettings settings, UUID officeId) {
        List<DictionarySnapshot> snapshots = new ArrayList<>();
        if (settings != null) {
            if (settings.getStyleguide() != null) {
                snapshots.add(snapshotForDictionary(settings.getStyleguide()));
            }
            if (settings.getGlossary() != null) {
                snapshots.add(snapshotForDictionary(settings.getGlossary()));
            }
        }
        List<Dictionary> stopwords = dataManager.load(Dictionary.class)
                .query("select d from editlab_Dictionary d where d.office.id = :officeId and d.kind = :kind")
                .parameter("officeId", officeId)
                .parameter("kind", DictionaryKind.STOPWORDS.getId())
                .list();
        stopwords.sort(Comparator.comparing(Dictionary::getName, Comparator.nullsLast(String::compareTo)));
        for (Dictionary dictionary : stopwords) {
            snapshots.add(snapshotForDictionary(dictionary));
        }
        return List.copyOf(snapshots);
    }

    private DictionarySnapshot snapshotForDictionary(Dictionary dictionary) {
        List<DictionaryEntry> entries = dataManager.load(DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e where e.dictionary.id = :dictionaryId "
                        + "order by e.term")
                .parameter("dictionaryId", dictionary.getId())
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