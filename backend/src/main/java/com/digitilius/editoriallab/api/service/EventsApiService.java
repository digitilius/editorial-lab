// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.generated.model.EventPage;
import com.digitilius.editoriallab.api.generated.model.EventType;
import com.digitilius.editoriallab.api.mapper.EventApiMapper;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.service.ArticleNotFoundException;
import com.digitilius.editoriallab.service.ArticleService;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.FetchPlans;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service("editlab_EventsApiService")
public class EventsApiService {

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 200;

    private final DataManager dataManager;
    private final ArticleService articleService;
    private final OfficeAccessService officeAccessService;
    private final EventApiMapper eventApiMapper;
    private final FetchPlan eventListFetchPlan;

    public EventsApiService(DataManager dataManager,
                            ArticleService articleService,
                            OfficeAccessService officeAccessService,
                            EventApiMapper eventApiMapper,
                            FetchPlans fetchPlans) {
        this.dataManager = dataManager;
        this.articleService = articleService;
        this.officeAccessService = officeAccessService;
        this.eventApiMapper = eventApiMapper;
        this.eventListFetchPlan = fetchPlans.builder(Event.class)
                .addFetchPlan(FetchPlan.BASE)
                .add("actor", actor -> actor
                        .addFetchPlan(FetchPlan.BASE)
                        .add("user", user -> user.addFetchPlan(FetchPlan.BASE)))
                .add("article", article -> article
                        .addFetchPlan(FetchPlan.BASE)
                        .add("office", office -> office.addFetchPlan(FetchPlan.BASE)))
                .build();
    }

    @Transactional(readOnly = true)
    public EventPage listArticleEvents(UUID userId, UUID articleId, @Nullable Integer page, @Nullable Integer size) {
        articleService.get(articleId).orElseThrow(() -> new ArticleNotFoundException(articleId));
        PageRequest paging = resolvePaging(page, size);

        Map<String, Object> params = new HashMap<>();
        params.put("article", dataManager.getReference(Article.class, articleId));
        String where = "e.article = :article";

        return loadPage(where, params, paging);
    }

    @Transactional(readOnly = true)
    public EventPage listOfficeEvents(UUID userId,
                                      UUID officeId,
                                      @Nullable OffsetDateTime from,
                                      @Nullable OffsetDateTime to,
                                      @Nullable EventType type,
                                      @Nullable UUID actor,
                                      @Nullable UUID article,
                                      @Nullable Integer page,
                                      @Nullable Integer size) {
        officeAccessService.requireActiveMembership(userId, officeId);
        if (from != null && to != null && from.isAfter(to)) {
            throw validation("from must not be after to");
        }
        PageRequest paging = resolvePaging(page, size);

        Map<String, Object> params = new HashMap<>();
        params.put("office", dataManager.getReference(EditorialOffice.class, officeId));

        StringBuilder where = new StringBuilder("e.office = :office");
        if (from != null) {
            where.append(" and e.at >= :from");
            params.put("from", from);
        }
        if (to != null) {
            where.append(" and e.at < :to");
            params.put("to", to);
        }
        if (type != null) {
            where.append(" and e.type = :eventType");
            params.put("eventType", EventApiMapper.typeFromApi(type).getId());
        }
        if (actor != null) {
            where.append(" and e.actor = :actor");
            params.put("actor", dataManager.getReference(Membership.class, actor));
        }
        if (article != null) {
            where.append(" and e.article = :filterArticle");
            params.put("filterArticle", dataManager.getReference(Article.class, article));
        }

        return loadPage(where.toString(), params, paging);
    }

    private EventPage loadPage(String whereClause, Map<String, Object> params, PageRequest paging) {
        String baseFrom = "from editlab_Event e where " + whereClause;

        var listLoader = dataManager.load(Event.class)
                .query("select e " + baseFrom + " order by e.at desc, e.id desc")
                .fetchPlan(eventListFetchPlan)
                .firstResult(paging.firstResult)
                .maxResults(paging.size);
        params.forEach(listLoader::parameter);
        List<Event> items = listLoader.list();

        var countLoader = dataManager.loadValue("select count(e) " + baseFrom, Long.class);
        params.forEach(countLoader::parameter);
        long total = countLoader.one();

        EventPage page = new EventPage(
                items.stream().map(eventApiMapper::toEvent).toList(),
                Math.toIntExact(total));
        page.setPage(paging.page);
        page.setSize(paging.size);
        return page;
    }

    private static PageRequest resolvePaging(@Nullable Integer page, @Nullable Integer size) {
        int resolvedPage = page == null ? DEFAULT_PAGE : page;
        int resolvedSize = size == null ? DEFAULT_SIZE : size;
        if (resolvedPage < 0) {
            throw validation("page must be >= 0");
        }
        if (resolvedSize < 1 || resolvedSize > MAX_PAGE_SIZE) {
            throw validation("size must be between 1 and 200");
        }
        int normalizedSize = Math.min(Math.max(resolvedSize, 1), MAX_PAGE_SIZE);
        return new PageRequest(resolvedPage, normalizedSize, resolvedPage * normalizedSize);
    }

    private static ApiException validation(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, message);
    }

    private record PageRequest(int page, int size, int firstResult) {
    }
}