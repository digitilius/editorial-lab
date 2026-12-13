// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.error.OperationNotImplementedException;
import com.digitilius.editoriallab.api.generated.api.EventsApi;
import com.digitilius.editoriallab.api.generated.model.EventPage;
import com.digitilius.editoriallab.api.generated.model.EventType;
import com.digitilius.editoriallab.api.service.EventsApiService;
import com.digitilius.editoriallab.security.CurrentUserService;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.UUID;

@RestController
public class EventsController implements EventsApi {

    private final CurrentUserService currentUserService;
    private final EventsApiService eventsApiService;

    public EventsController(CurrentUserService currentUserService,
                            EventsApiService eventsApiService) {
        this.currentUserService = currentUserService;
        this.eventsApiService = eventsApiService;
    }

    @Override
    public EventPage listArticleEvents(UUID id, Integer page, Integer size) {
        UUID userId = currentUserService.requireUserId();
        return eventsApiService.listArticleEvents(userId, id, page, size);
    }

    @Override
    public EventPage listOfficeEvents(UUID id,
                                      @Nullable OffsetDateTime from,
                                      @Nullable OffsetDateTime to,
                                      @Nullable EventType type,
                                      @Nullable UUID actor,
                                      @Nullable UUID article,
                                      Integer page,
                                      Integer size) {
        UUID userId = currentUserService.requireUserId();
        return eventsApiService.listOfficeEvents(userId, id, from, to, type, actor, article, page, size);
    }

    @Override
    public String streamEvents(@Nullable String lastEventID) {
        throw new OperationNotImplementedException("streamEvents");
    }
}