// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptStatus;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.security.CurrentUserService;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.Sort;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service("editlab_PromptVersionService")
public class PromptVersionService {

    private final DataManager dataManager;
    private final CurrentUserService currentUserService;
    private final ObjectMapper objectMapper;

    public PromptVersionService(DataManager dataManager,
                                CurrentUserService currentUserService,
                                ObjectMapper objectMapper) {
        this.dataManager = dataManager;
        this.currentUserService = currentUserService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public PromptVersion createDraft(UUID promptId, @Nullable UUID optionalSourceVersionId) {
        Prompt prompt = dataManager.load(Prompt.class).id(promptId).one();
        User author = currentUserService.requireUser();

        int nextNumber = nextVersionNumber(promptId);

        PromptVersion draft = dataManager.create(PromptVersion.class);
        draft.setPrompt(prompt);
        draft.setNumber(nextNumber);
        draft.setStatus(PromptStatus.DRAFT);
        draft.setAuthor(author);
        draft.setText("");

        PromptVersion source = resolveSourceVersion(promptId, optionalSourceVersionId);
        if (source != null) {
            draft.setText(source.getText() != null ? source.getText() : "");
            draft.setModel(source.getModel());
            draft.setParams(source.getParams());
        }

        return dataManager.save(draft);
    }

    @Transactional
    public PromptVersion updateDraft(UUID versionId, String text, @Nullable String model, @Nullable String params) {
        PromptVersion version = loadVersion(versionId);
        if (version.getStatus() != PromptStatus.DRAFT) {
            throw new PromptVersionException(PromptVersionException.Code.ILLEGAL_TRANSITION);
        }
        validateParams(params);
        version.setText(text != null ? text : "");
        version.setModel(model);
        version.setParams(params);
        return dataManager.save(version);
    }

    @Transactional
    public PromptVersion sendToReview(UUID versionId) {
        PromptVersion version = loadVersion(versionId);
        if (version.getStatus() != PromptStatus.DRAFT) {
            throw new PromptVersionException(PromptVersionException.Code.ILLEGAL_TRANSITION);
        }
        requireNonBlankText(version.getText());
        validateParams(version.getParams());
        version.setStatus(PromptStatus.ON_REVIEW);
        return dataManager.save(version);
    }

    @Transactional
    public PromptVersionApproveResult approve(UUID versionId) {
        PromptVersion version = loadVersion(versionId);
        if (version.getStatus() != PromptStatus.ON_REVIEW) {
            throw new PromptVersionException(PromptVersionException.Code.ILLEGAL_TRANSITION);
        }
        requireNonBlankText(version.getText());
        validateParams(version.getParams());

        User reviewer = currentUserService.requireUser();
        OffsetDateTime now = OffsetDateTime.now();
        version.setStatus(PromptStatus.APPROVED);
        version.setReviewer(reviewer);
        version.setReviewedAt(now);
        version.setApprovedAt(now);

        UUID promptId = version.getPrompt().getId();
        List<PromptVersion> previouslyApproved = dataManager.load(PromptVersion.class)
                .query("select pv from editlab_PromptVersion pv "
                        + "where pv.prompt.id = :promptId and pv.status = :status and pv.id <> :versionId")
                .parameter("promptId", promptId)
                .parameter("status", PromptStatus.APPROVED.getId())
                .parameter("versionId", versionId)
                .list();

        SaveContext saveContext = new SaveContext().saving(version);
        for (PromptVersion other : previouslyApproved) {
            other.setStatus(PromptStatus.RETIRED);
            other.setRetiredAt(now);
            saveContext.saving(other);
        }
        dataManager.save(saveContext);

        boolean reviewerEqualsAuthor = version.getAuthor() != null
                && Objects.equals(version.getAuthor().getId(), reviewer.getId());
        return new PromptVersionApproveResult(version, reviewerEqualsAuthor);
    }

    @Transactional
    public PromptVersion reject(UUID versionId, String reviewComment) {
        PromptVersion version = loadVersion(versionId);
        if (version.getStatus() != PromptStatus.ON_REVIEW) {
            throw new PromptVersionException(PromptVersionException.Code.ILLEGAL_TRANSITION);
        }
        if (reviewComment == null || reviewComment.isBlank()) {
            throw new PromptVersionException(PromptVersionException.Code.MISSING_REVIEW_COMMENT);
        }

        User reviewer = currentUserService.requireUser();
        OffsetDateTime now = OffsetDateTime.now();
        version.setStatus(PromptStatus.RETIRED);
        version.setReviewer(reviewer);
        version.setReviewedAt(now);
        version.setRetiredAt(now);
        version.setReviewComment(reviewComment.trim());
        return dataManager.save(version);
    }

    @Transactional
    public PromptVersion retire(UUID versionId) {
        PromptVersion version = loadVersion(versionId);
        if (version.getStatus() != PromptStatus.APPROVED) {
            throw new PromptVersionException(PromptVersionException.Code.ILLEGAL_TRANSITION);
        }
        version.setStatus(PromptStatus.RETIRED);
        version.setRetiredAt(OffsetDateTime.now());
        return dataManager.save(version);
    }

    private PromptVersion loadVersion(UUID versionId) {
        return dataManager.load(PromptVersion.class).id(versionId).one();
    }

    private int nextVersionNumber(UUID promptId) {
        Integer max = dataManager.loadValue(
                        "select max(pv.number) from editlab_PromptVersion pv where pv.prompt.id = :promptId",
                        Integer.class)
                .parameter("promptId", promptId)
                .optional()
                .orElse(null);
        return max == null ? 1 : max + 1;
    }

    @Nullable
    private PromptVersion resolveSourceVersion(UUID promptId, @Nullable UUID optionalSourceVersionId) {
        if (optionalSourceVersionId != null) {
            PromptVersion source = dataManager.load(PromptVersion.class).id(optionalSourceVersionId).one();
            if (source.getPrompt() == null || !Objects.equals(source.getPrompt().getId(), promptId)) {
                throw new PromptVersionException(PromptVersionException.Code.ILLEGAL_TRANSITION,
                        "Source version does not belong to the prompt");
            }
            return source;
        }
        return dataManager.load(PromptVersion.class)
                .query("select pv from editlab_PromptVersion pv where pv.prompt.id = :promptId")
                .parameter("promptId", promptId)
                .sort(Sort.by(Sort.Direction.DESC, "number"))
                .maxResults(1)
                .optional()
                .orElse(null);
    }

    private void requireNonBlankText(String text) {
        if (text == null || text.isBlank()) {
            throw new PromptVersionException(PromptVersionException.Code.BLANK_TEXT);
        }
    }

    private void validateParams(@Nullable String params) {
        if (params == null || params.isBlank()) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(params.trim());
            if (node == null || !node.isObject()) {
                throw new PromptVersionException(PromptVersionException.Code.INVALID_PARAMS);
            }
        } catch (JacksonException e) {
            throw new PromptVersionException(PromptVersionException.Code.INVALID_PARAMS);
        }
    }
}