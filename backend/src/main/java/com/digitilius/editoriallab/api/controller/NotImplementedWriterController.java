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
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@RestController
public class NotImplementedWriterController implements WriterApi {

    @Override
    public SourceDocument addSource(UUID id, SourceDocumentCreate sourceDocumentCreate) {
        throw new OperationNotImplementedException("addSource");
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
        throw new OperationNotImplementedException("deleteSource");
    }

    @Override
    public Outline getOutline(UUID id) {
        throw new OperationNotImplementedException("getOutline");
    }

    @Override
    public List<ChatMessage> listChat(UUID id, @Nullable OffsetDateTime after) {
        throw new OperationNotImplementedException("listChat");
    }

    @Override
    public List<SourceDocument> listSources(UUID id) {
        throw new OperationNotImplementedException("listSources");
    }

    @Override
    public ChatMessage postChat(UUID id, ChatMessageCreate chatMessageCreate) {
        throw new OperationNotImplementedException("postChat");
    }

    @Override
    public Outline putOutline(UUID id, Outline outline) {
        throw new OperationNotImplementedException("putOutline");
    }

    @Override
    public JobAccepted writerDraft(UUID id) {
        throw new OperationNotImplementedException("writerDraft");
    }
}