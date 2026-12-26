// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.Membership;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

@Component("editlab_PublicationHtmlBuilder")
public class PublicationHtmlBuilder {

    private final PublicationAttributionSupport attributionSupport;

    public PublicationHtmlBuilder(PublicationAttributionSupport attributionSupport) {
        this.attributionSupport = attributionSupport;
    }

    public String buildFullContent(
            String bodyHtml,
            Article article,
            ArticlePublication publication,
            @Nullable Membership proofreadEditor) {
        StringBuilder html = new StringBuilder();
        String editorNote = publication.getEditorNote();
        if (editorNote != null && !editorNote.isBlank()) {
            html.append("<aside><p><em>")
                    .append(PublicationAttributionSupport.HtmlEscapes.html(editorNote.trim()))
                    .append("</em></p></aside>\n");
        }
        html.append(bodyHtml);
        String byline = attributionSupport.buildBylineHtml(article, publication, proofreadEditor);
        if (!byline.isBlank()) {
            html.append('\n').append(byline);
        }
        if (Boolean.TRUE.equals(publication.getAiDisclosure())) {
            html.append("<p><em>")
                    .append(PublicationAttributionSupport.HtmlEscapes.html(
                            PublicationAttributionSupport.AI_DISCLOSURE_TEXT))
                    .append("</em></p>\n");
        }
        String originalUrl = attributionSupport.originalUrl(article);
        if (originalUrl != null) {
            String label = attributionSupport.originalLabel(article);
            String safeLabel = PublicationAttributionSupport.HtmlEscapes.html(label == null ? "Оригинал" : label);
            String safeUrl = PublicationAttributionSupport.HtmlEscapes.html(originalUrl);
            html.append("<p><a href=\"").append(safeUrl).append("\" rel=\"noopener\">")
                    .append(safeLabel)
                    .append("</a></p>\n");
        }
        return html.toString().trim();
    }
}