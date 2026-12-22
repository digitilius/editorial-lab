// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.input;

import com.digitilius.editoriallab.checks.model.SourceDocText;
import com.digitilius.editoriallab.entity.SourceDocument;
import io.jmix.core.DataManager;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component("editlab_SourceDocumentTextProvider")
public class SourceDocumentTextProvider implements SourceDocTextProvider {

    private final DataManager dataManager;

    public SourceDocumentTextProvider(DataManager dataManager) {
        this.dataManager = dataManager;
    }

    @Override
    public List<SourceDocText> textsForArticle(UUID articleId, UUID textVersionId) {
        List<SourceDocument> rows = dataManager.load(SourceDocument.class)
                .query("select s from editlab_SourceDocument s where s.article.id = :articleId "
                        + "order by s.addedAt asc, s.id asc")
                .parameter("articleId", articleId)
                .list();
        List<SourceDocText> result = new ArrayList<>(rows.size());
        for (SourceDocument row : rows) {
            String text = row.getText();
            if (text == null || text.isBlank()) {
                continue;
            }
            result.add(new SourceDocText(row.getId(), row.getTitle(), text));
        }
        return result;
    }
}
