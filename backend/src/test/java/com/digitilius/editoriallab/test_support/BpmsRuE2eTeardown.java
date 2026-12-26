// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.GlossaryDecision;
import com.digitilius.editoriallab.entity.LlmTrace;
import com.digitilius.editoriallab.entity.OfficeFeedSource;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.entity.ReleaseDecision;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.entity.UsageRecord;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.data.PersistenceHints;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Office-scoped deletes for {@code Step9BpmsRuAcceptanceIntegrationTest} only. */
public final class BpmsRuE2eTeardown {

    private BpmsRuE2eTeardown() {}

    public static void deleteForOffice(DataManager dataManager, UUID officeId) {
        if (officeId == null) {
            return;
        }
        List<Object> toRemove = new ArrayList<>();
        toRemove.addAll(dataManager.load(LlmTrace.class)
                .query("select t from editlab_LlmTrace t where t.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(UsageRecord.class)
                .query("select u from editlab_UsageRecord u where u.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(Anchor.class)
                .query("select a from editlab_Anchor a where a.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(Source.class)
                .query("select s from editlab_Source s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(GlossaryDecision.class)
                .query("select d from editlab_GlossaryDecision d where d.entry.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(ReleaseDecision.class)
                .query("select d from editlab_ReleaseDecision d where d.article.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(Finding.class)
                .query("select f from editlab_Finding f where f.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(CheckRun.class)
                .query("select r from editlab_CheckRun r where r.article.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(ArticlePublication.class)
                .query("select p from editlab_ArticlePublication p where p.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(SourceDocument.class)
                .query("select s from editlab_SourceDocument s where s.article.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(DigestItem.class)
                .query("select i from editlab_DigestItem i where i.digest.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(Digest.class)
                .query("select d from editlab_Digest d where d.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(OfficeFeedSource.class)
                .query("select s from editlab_OfficeFeedSource s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(OfficeProcess.class)
                .query("select p from editlab_OfficeProcess p where p.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(PublicationTarget.class)
                .query("select t from editlab_PublicationTarget t where t.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        toRemove.addAll(dataManager.load(Styleguide.class)
                .query("select s from editlab_Styleguide s where s.office.id = :officeId")
                .parameter("officeId", officeId)
                .list());
        if (!toRemove.isEmpty()) {
            dataManager.save(new SaveContext()
                    .removing(toRemove)
                    .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true));
        }
    }
}