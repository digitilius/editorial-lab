// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.api.mapper.ArticleApiMapper;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.User;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class PublicationAttributionSupportTest {

    private static final Pattern AUTHOR_LABEL = Pattern.compile("Автор:");

    private final PublicationAttributionSupport support =
            new PublicationAttributionSupport(new ArticleApiMapper(JsonMapper.builder().build()));

    @Test
    void bylineIncludesAuthorLabelOnce() {
        Article article = new Article();
        EditorialOffice office = new EditorialOffice();
        office.setName("Demo office");
        article.setOffice(office);
        Membership author = membership("Ivan", "Author");
        article.setAuthor(author);
        ArticlePublication publication = new ArticlePublication();

        String byline = support.buildBylineText(article, publication, null);

        assertThat(countMatches(AUTHOR_LABEL, byline)).isEqualTo(1);
    }

    private static int countMatches(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static Membership membership(String first, String last) {
        User user = new User();
        user.setFirstName(first);
        user.setLastName(last);
        Membership membership = new Membership();
        membership.setUser(user);
        membership.setRole(MembershipRole.EDITOR);
        membership.setActive(true);
        return membership;
    }
}