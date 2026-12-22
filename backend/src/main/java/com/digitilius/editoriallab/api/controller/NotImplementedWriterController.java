// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.error.OperationNotImplementedException;
import com.digitilius.editoriallab.api.generated.api.WriterApi;
import com.digitilius.editoriallab.api.generated.model.ChatMessage;
import com.digitilius.editoriallab.api.generated.model.ChatMessageCreate;
import com.digitilius.editoriallab.api.generated.model.JobAccepted;
import com.digitilius.editoriallab.api.generated.model.Outline;
import com.digitilius.editoriallab.api.generated.model.SourceDocument;
import com.digitilius.editoriallab.api.generated.model.SourceDocumentCreate;
import com.digitilius.editoriallab.api.service.OutlineApiService;
import com.digitilius.editoriallab.api.service.SourceApiService;
import com.digitilius.editoriallab.security.CurrentUserService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@RestController
public class NotImplementedWriterController implements WriterApi {

    private final CurrentUserService currentUserService;
    private final SourceApiService sourceApiService;
    private final OutlineApiService outlineApiService;

    public NotImplementedWriterController(
            CurrentUserService currentUserService,
            SourceApiService sourceApiService,
            OutlineApiService outlineApiService) {
        this.currentUserService = currentUserService;
        this.sourceApiService = sourceApiService;
        this.outlineApiService = outlineApiService;
    }

    @Override
    @PostMapping(
            value = WriterApi.PATH_ADD_SOURCE,
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = {MediaType.APPLICATION_JSON_VALUE, "application/problem+json"})
    @ResponseStatus(HttpStatus.CREATED)
    public SourceDocument addSource(UUID id, SourceDocumentCreate sourceDocumentCreate) {
        UUID userId = currentUserService.requireUserId();
        return sourceApiService.addSource(userId, id, sourceDocumentCreate);
    }

    @PostMapping(
            value = WriterApi.PATH_ADD_SOURCE,
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = {MediaType.APPLICATION_JSON_VALUE, "application/problem+json"})
    @ResponseStatus(HttpStatus.CREATED)
    SourceDocument addSourceFromFile(
            @PathVariable("id") UUID id,
            @RequestPart(value = "file", required = true) MultipartFile file,
            @RequestParam(value = "title", required = false) @Nullable String title) {
        UUID userId = currentUserService.requireUserId();
        return sourceApiService.addSourceFromFile(userId, id, file, title);
    }

    @Override
    public ChatMessage decideProposal(UUID id, String decision) {
        throw new OperationNotImplementedException("decideProposal");
    }

    @Override
    public void cancelChat(UUID id) {
        throw new OperationNotImplementedException("cancelChat");
    }

    @Override
    public void deleteSource(UUID id) {
        UUID userId = currentUserService.requireUserId();
        sourceApiService.deleteSource(userId, id);
    }

    @Override
    public Outline getOutline(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return outlineApiService.getOutline(userId, id);
    }

    @Override
    public List<ChatMessage> listChat(UUID id, @Nullable OffsetDateTime after) {
        throw new OperationNotImplementedException("listChat");
    }

    @Override
    public List<SourceDocument> listSources(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return sourceApiService.listSources(userId, id);
    }

    @Override
    public ChatMessage postChat(UUID id, ChatMessageCreate chatMessageCreate) {
        throw new OperationNotImplementedException("postChat");
    }

    @Override
    public Outline putOutline(UUID id, Outline outline) {
        UUID userId = currentUserService.requireUserId();
        return outlineApiService.putOutline(userId, id, outline);
    }

    @Override
    public JobAccepted writerDraft(UUID id) {
        throw new OperationNotImplementedException("writerDraft");
    }
}