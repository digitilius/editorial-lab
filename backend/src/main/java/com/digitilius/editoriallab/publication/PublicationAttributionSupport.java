// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.OfficeFeedSource;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

@Component("editlab_PublicationAttributionSupport")
public class PublicationAttributionSupport {

    public static final String AI_DISCLOSURE_TEXT =
            "Перевод подготовлен с использованием ИИ-ассистента и отредактирован человеком.";

    private final ArticleApiMapper articleApiMapper;

    public PublicationAttributionSupport(ArticleApiMapper articleApiMapper) {
        this.articleApiMapper = articleApiMapper;
    }

    public String buildBylineText(
            Article article,
            ArticlePublication publication,
            @Nullable Membership proofreadEditor) {
        StringBuilder line = new StringBuilder();
        appendPart(line, "Оригинал", originalSourceLabel(article));
        appendPart(line, "Автор", memberDisplayName(article.getAuthor()));
        OffsetDateTime originalDate = publication.getOriginalPublishedAt();
        if (originalDate == null && article.getDigestItem() != null) {
            originalDate = article.getDigestItem().getPublishedAt();
        }
        if (originalDate != null) {
            appendRaw(line, originalDate.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")));
        }
        if (article.getOffice() != null) {
            appendPart(line, "Перевод", article.getOffice().getName());
        }
        appendPart(line, "Автор", memberDisplayName(article.getAuthor()));
        if (proofreadEditor != null) {
            appendPart(line, "Перевод и редактура", memberDisplayName(proofreadEditor));
        }
        String result = line.toString().trim();
        if (result.isEmpty()) {
            return "";
        }
        return result.endsWith(".") ? result : result + ".";
    }

  /** HTML-safe byline wrapped in {@code <p>}. */
    public String buildBylineHtml(
            Article article,
            com.digitilius.editoriallab.entity.ArticlePublication publication,
            @Nullable Membership proofreadEditor) {
        String text = buildBylineText(article, publication, proofreadEditor);
        if (text.isBlank()) {
            return "";
        }
        return "<p>" + HtmlEscapes.html(text) + "</p>";
    }

    @Nullable
    public String originalUrl(Article article) {
        DigestItem item = article.getDigestItem();
        if (item == null || item.getSourceUrl() == null || item.getSourceUrl().isBlank()) {
            return null;
        }
        return item.getSourceUrl().trim();
    }

    @Nullable
    public String originalLabel(Article article) {
        DigestItem item = article.getDigestItem();
        if (item == null) {
            return "Оригинал";
        }
        OfficeFeedSource feed = item.getFeedSource();
        if (feed != null && feed.getTitle() != null && !feed.getTitle().isBlank()) {
            return feed.getTitle().trim();
        }
        String url = item.getSourceUrl();
        if (url != null && !url.isBlank()) {
            try {
                URI uri = URI.create(url.trim());
                if (uri.getHost() != null) {
                    return uri.getHost();
                }
            } catch (IllegalArgumentException ignored) {
                return url;
            }
        }
        if (item.getTitle() != null && !item.getTitle().isBlank()) {
            return item.getTitle().trim();
        }
        return "Оригинал";
    }

    @Nullable
    private String memberDisplayName(@Nullable Membership membership) {
        var ref = articleApiMapper.toMemberRef(membership);
        return ref == null ? null : ref.getFullName();
    }

    @Nullable
    private static String originalSourceLabel(Article article) {
        DigestItem item = article.getDigestItem();
        if (item == null) {
            return null;
        }
        if (item.getSourceUrl() != null && !item.getSourceUrl().isBlank()) {
            return item.getSourceUrl().trim();
        }
        return item.getTitle();
    }

    private static void appendPart(StringBuilder line, String label, @Nullable String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!line.isEmpty()) {
            line.append(' ');
        }
        line.append(label).append(": ").append(value.trim()).append('.');
    }

    private static void appendRaw(StringBuilder line, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!line.isEmpty()) {
            line.append(' ');
        }
        line.append(value.trim()).append('.');
    }

    static final class HtmlEscapes {
        private HtmlEscapes() {}

        static String html(String text) {
            return text.replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                    .replace("\"", "&quot;");
        }
    }
}