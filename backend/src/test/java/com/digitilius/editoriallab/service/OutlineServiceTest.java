// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.outline.OutlineCodec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutlineServiceTest extends ArticleDraftServicesTest {

    @Autowired
    OutlineService outlineService;

    @Autowired
    OutlineCodec outlineCodec;

    @Autowired
    ObjectMapper objectMapper;

    @Test
    void getOnMissingOutlineReturnsRevisionZeroAndEmptyItems() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(),
                "Outline empty",
                ArticleSource.WRITER,
                null,
                null,
                null));
        toRemove.add(article);

        OutlineState state = runAs(authorA, () -> outlineService.get(article.getId()).orElseThrow());
        assertThat(state.revision()).isZero();
        assertThat(state.items()).isEmpty();
    }

    @Test
    void corruptStoredOutlineReadsAsEmptyRevisionZero() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(),
                "Corrupt",
                ArticleSource.WRITER,
                null,
                null,
                null));
        article.setOutline("{not json");
        runAs(authorA, () -> dataManager.save(article));
        toRemove.add(article);

        OutlineState state = runAs(authorA, () -> outlineService.get(article.getId()).orElseThrow());
        assertThat(state.revision()).isZero();
        assertThat(state.items()).isEmpty();
    }

    @Test
    void saveFromApiIncrementsRevisionAndRejectsStale() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(),
                "Save api",
                ArticleSource.WRITER,
                null,
                null,
                null));
        toRemove.add(article);

        com.digitilius.editoriallab.api.generated.model.Outline first =
                minimalApiOutline(0, "Section one");
        OutlineState saved = runAs(authorA, () -> outlineService.saveFromApi(article.getId(), 0, first));
        assertThat(saved.revision()).isEqualTo(1);

        assertThatThrownBy(() -> runAs(authorA, () -> outlineService.saveFromApi(article.getId(), 0, first)))
                .isInstanceOf(OutlineConflictException.class)
                .extracting(e -> ((OutlineConflictException) e).getReason())
                .isEqualTo(OutlineConflictException.Reason.STALE_REVISION);
    }

    @Test
    void apiPutMergesSourceRefsByItemId() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(),
                "Merge refs",
                ArticleSource.WRITER,
                null,
                null,
                null));
        toRemove.add(article);

        UUID sourceId = UUID.randomUUID();
        String storedJson = """
                {"revision":1,"items":[{"id":"keep-me","text":"Old text","sourceRefs":["%s"],"children":[]}]}
                """.formatted(sourceId);
        article.setOutline(storedJson);
        runAs(authorA, () -> dataManager.save(article));

        com.digitilius.editoriallab.api.generated.model.OutlineItem item =
                new com.digitilius.editoriallab.api.generated.model.OutlineItem("New text");
        item.setId("keep-me");
        com.digitilius.editoriallab.api.generated.model.Outline api =
                new com.digitilius.editoriallab.api.generated.model.Outline(
                        java.util.List.of(item));
        api.setRevision(1);

        runAs(authorA, () -> outlineService.saveFromApi(article.getId(), 1, api));

        Article reloaded = runAs(authorA, () -> dataManager.load(Article.class).id(article.getId()).one());
        OutlineState parsed = outlineCodec.parse(reloaded.getOutline());
        assertThat(parsed.revision()).isEqualTo(2);
        assertThat(parsed.items()).hasSize(1);
        assertThat(parsed.items().get(0).text()).isEqualTo("New text");
        assertThat(parsed.items().get(0).sourceRefs()).containsExactly(sourceId.toString());
    }

    @Test
    void saveFromAgentReplacesSourceRefsOnRemovedIds() {
        Article article = runAs(authorA, () -> articleService.create(
                officeOne.getId(),
                "Agent replace",
                ArticleSource.WRITER,
                null,
                null,
                null));
        toRemove.add(article);

        UUID oldSource = UUID.randomUUID();
        article.setOutline("""
                {"revision":2,"items":[{"id":"gone","text":"x","sourceRefs":["%s"],"children":[]}]}
                """.formatted(oldSource));
        runAs(authorA, () -> dataManager.save(article));

        ObjectNode agentBody = objectMapper.createObjectNode();
        agentBody.put("thesis", "Agent thesis");
        ArrayNode items = agentBody.putArray("items");
        ObjectNode item = objectMapper.createObjectNode();
        item.put("text", "Fresh section");
        item.putArray("children");
        ArrayNode refs = item.putArray("sourceRefs");
        refs.add(UUID.randomUUID().toString());
        items.add(item);

        OutlineState saved = runAs(authorA, () -> outlineService.saveFromAgent(article.getId(), 2, agentBody));
        assertThat(saved.revision()).isEqualTo(3);
        assertThat(saved.items()).hasSize(1);
        assertThat(saved.items().get(0).id()).matches("^o_[0-9a-z]{10}$");
        assertThat(saved.items().get(0).sourceRefs()).hasSize(1);
        assertThat(saved.items().get(0).sourceRefs().get(0)).isNotEqualTo(oldSource.toString());

        Optional<OutlineState> roundTrip = runAs(authorA, () -> outlineService.getForArticle(article.getId()));
        assertThat(roundTrip).isPresent();
        assertThat(roundTrip.orElseThrow().thesis()).isEqualTo("Agent thesis");
    }

    private com.digitilius.editoriallab.api.generated.model.Outline minimalApiOutline(int revision, String text) {
        com.digitilius.editoriallab.api.generated.model.OutlineItem item =
                new com.digitilius.editoriallab.api.generated.model.OutlineItem(text);
        com.digitilius.editoriallab.api.generated.model.Outline outline =
                new com.digitilius.editoriallab.api.generated.model.Outline(java.util.List.of(item));
        outline.setRevision(revision);
        return outline;
    }

    private <T> T runAs(com.digitilius.editoriallab.entity.User user, java.util.function.Supplier<T> action) {
        return systemAuthenticator.withUser(user.getUsername(), action::get);
    }

    private void runAs(com.digitilius.editoriallab.entity.User user, Runnable action) {
        systemAuthenticator.runWithUser(user.getUsername(), action);
    }
}
