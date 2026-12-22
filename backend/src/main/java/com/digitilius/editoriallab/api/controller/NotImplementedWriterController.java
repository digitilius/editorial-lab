// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.generated.api.WriterApi;
import com.digitilius.editoriallab.api.generated.model.ChatMessage;
import com.digitilius.editoriallab.api.generated.model.ChatMessageCreate;
import com.digitilius.editoriallab.api.generated.model.JobAccepted;
import com.digitilius.editoriallab.api.generated.model.Outline;
import com.digitilius.editoriallab.api.generated.model.SourceDocument;
import com.digitilius.editoriallab.api.generated.model.SourceDocumentCreate;
import com.digitilius.editoriallab.api.service.ChatApiService;
import com.digitilius.editoriallab.api.service.OutlineApiService;
import com.digitilius.editoriallab.api.service.SourceApiService;
import com.digitilius.editoriallab.api.service.WriterDraftApiService;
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
    private final ChatApiService chatApiService;
    private final WriterDraftApiService writerDraftApiService;

    public NotImplementedWriterController(
            CurrentUserService currentUserService,
            SourceApiService sourceApiService,
            OutlineApiService outlineApiService,
            ChatApiService chatApiService,
            WriterDraftApiService writerDraftApiService) {
        this.currentUserService = currentUserService;
        this.sourceApiService = sourceApiService;
        this.outlineApiService = outlineApiService;
        this.chatApiService = chatApiService;
        this.writerDraftApiService = writerDraftApiService;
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
        UUID userId = currentUserService.requireUserId();
        return chatApiService.decideProposal(userId, id, decision);
    }

    @Override
    public void cancelChat(UUID id) {
        UUID userId = currentUserService.requireUserId();
        chatApiService.cancelChat(userId, id);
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
        UUID userId = currentUserService.requireUserId();
        return chatApiService.listChat(userId, id, after);
    }

    @Override
    public List<SourceDocument> listSources(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return sourceApiService.listSources(userId, id);
    }

    @Override
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ChatMessage postChat(UUID id, ChatMessageCreate chatMessageCreate) {
        UUID userId = currentUserService.requireUserId();
        return chatApiService.postChat(userId, id, chatMessageCreate);
    }

    @Override
    public Outline putOutline(UUID id, Outline outline) {
        UUID userId = currentUserService.requireUserId();
        return outlineApiService.putOutline(userId, id, outline);
    }

    @Override
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobAccepted writerDraft(UUID id) {
        UUID userId = currentUserService.requireUserId();
        return writerDraftApiService.startDraft(userId, id);
    }
}