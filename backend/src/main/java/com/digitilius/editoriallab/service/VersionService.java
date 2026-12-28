// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.checks.anchor.FindingReanchorService;
import com.digitilius.editoriallab.security.CurrentUserService;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.AuthorKind;
import com.digitilius.editoriallab.entity.EventType;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserKind;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.translation.TranslationReviseJobIdempotency;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.Sort;
import jakarta.persistence.LockModeType;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service("editlab_VersionService")
public class VersionService {

    private static final int MAX_COMMENT_LENGTH = 255;

    private final DataManager dataManager;
    private final CurrentUserService currentUserService;
    private final DocumentProcessor documentProcessor;
    private final ObjectMapper objectMapper;
    private final MembershipService membershipService;
    private final EventLog eventLog;
    private final FindingReanchorService findingReanchorService;

    public VersionService(DataManager dataManager,
                          CurrentUserService currentUserService,
                          DocumentProcessor documentProcessor,
                          ObjectMapper objectMapper,
                          MembershipService membershipService,
                          EventLog eventLog,
                          FindingReanchorService findingReanchorService) {
        this.dataManager = dataManager;
        this.currentUserService = currentUserService;
        this.documentProcessor = documentProcessor;
        this.objectMapper = objectMapper;
        this.membershipService = membershipService;
        this.eventLog = eventLog;
        this.findingReanchorService = findingReanchorService;
    }

    @Transactional
    public TextVersion commit(UUID articleId,
                              VersionReason reason,
                              @Nullable UUID handoverFromMembershipId,
                              @Nullable UUID handoverToMembershipId,
                              @Nullable String comment) {
        UUID userId = currentUserService.requireUserId();
        return commitAs(articleId, userId, reason, handoverFromMembershipId, handoverToMembershipId, comment);
    }

    /**
     * Records the handover of an article from one membership to another as a version with reason
     * {@code HANDOVER}, on behalf of the receiving member. Unlike {@link #commit}, the receiver does not
     * have to be the current assignee: the article is handed over while it waits in a pool, or back to
     * the author after a review. The caller has already checked that the current user may do this; the
     * current user is recorded as the one who committed the version.
     */
    @Transactional
    public TextVersion commitHandover(UUID articleId,
                                      UUID handoverFromMembershipId,
                                      UUID handoverToMembershipId,
                                      @Nullable String comment) {
        return commitAs(articleId, currentUserService.requireUserId(), VersionReason.HANDOVER,
                handoverFromMembershipId, handoverToMembershipId, comment);
    }

    private TextVersion commitAs(UUID articleId,
                                 UUID userId,
                                 VersionReason reason,
                                 @Nullable UUID handoverFromMembershipId,
                                 @Nullable UUID handoverToMembershipId,
                                 @Nullable String comment) {
        Article article = dataManager.load(Article.class)
                .id(articleId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .optional()
                .orElseThrow(() -> new ArticleNotFoundException(articleId));

        Membership assignee = article.getCurrentAssignee();
        if (reason != VersionReason.HANDOVER && (assignee == null || assignee.getUser() == null
                || !Objects.equals(userId, assignee.getUser().getId()))) {
            throw new DraftConflictException(DraftConflictException.Reason.NOT_ASSIGNEE);
        }

        Membership committedBy = membershipService.findActiveMembership(userId, article.getOffice().getId())
                .orElseThrow(com.digitilius.editoriallab.security.NotOfficeMemberException::new);
        validateHandover(reason, handoverFromMembershipId, handoverToMembershipId, article);

        String draftJson = article.getWorkingDraft();
        if (draftJson == null || draftJson.isBlank()) {
            throw new IllegalStateException("Article has no working draft to commit");
        }

        NormalizedDocument normalized = documentProcessor.normalize(draftJson);
        String canonicalDocument = documentProcessor.canonicalJson().canonicalize(normalized.document());
        String hash = documentProcessor.canonicalJson().sha256Hex(normalized.document());

        TextVersion previousVersion = article.getCurrentVersion();

        int nextNumber = nextVersionNumber(article);
        User user = currentUserService.requireUser();

        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(article.getOffice());
        version.setNumber(nextNumber);
        version.setDocument(canonicalDocument);
        version.setPlainText(normalized.plainText());
        version.setHash(hash);
        version.setReason(reason);
        version.setCommittedBy(committedBy);
        version.setAuthorKind(authorKindForUser(user));
        version.setComment(trimComment(comment));
        if (reason == VersionReason.HANDOVER) {
            version.setHandoverFrom(loadOfficeMembership(handoverFromMembershipId, article));
            version.setHandoverTo(loadOfficeMembership(handoverToMembershipId, article));
        }

        article.setCurrentVersion(version);
        article.setWorkingDraftDirty(false);

        dataManager.save(new SaveContext().saving(version, article));

        if (previousVersion != null) {
            findingReanchorService.reanchorOnCommit(article, previousVersion, version);
        }

        Map<String, Object> versionPayload = Map.of(
                "number", version.getNumber(),
                "reason", reason.getId());
        eventLog.append(
                EventType.VERSION_COMMITTED,
                article.getOffice(),
                article,
                committedBy,
                "TextVersion",
                version.getId(),
                versionPayload);
        eventLog.append(
                EventType.ARTICLE_CHANGED,
                article.getOffice(),
                article,
                committedBy,
                null,
                null,
                Map.of("fields", List.of("currentVersion")));

        return version;
    }

    /**
     * Commits agent text version 1 during async writer draft (no current-assignee check).
     */
    @Transactional
    public TextVersion commitAgentFirstVersion(
            UUID articleId,
            String normalizedDocumentJson,
            @Nullable String model,
            @Nullable UUID promptVersionId,
            UUID agentMembershipId) {
        Article article = dataManager.load(Article.class)
                .id(articleId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .optional()
                .orElseThrow(() -> new ArticleNotFoundException(articleId));

        if (article.getSource() != ArticleSource.WRITER) {
            throw new IllegalStateException("Writer agent commit requires source writer");
        }
        if (article.getCurrentVersion() != null) {
            throw new IllegalStateException("Article already has a committed version");
        }

        NormalizedDocument normalized = documentProcessor.normalize(normalizedDocumentJson);
        String canonicalDocument = documentProcessor.canonicalJson().canonicalize(normalized.document());
        String hash = documentProcessor.canonicalJson().sha256Hex(normalized.document());

        Membership agentMembership = loadOfficeMembership(agentMembershipId, article);

        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(article.getOffice());
        version.setNumber(1);
        version.setDocument(canonicalDocument);
        version.setPlainText(normalized.plainText());
        version.setHash(hash);
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(agentMembership);
        version.setAuthorKind(AuthorKind.AGENT);
        version.setModel(model);
        if (promptVersionId != null) {
            dataManager.load(PromptVersion.class).id(promptVersionId).optional().ifPresent(version::setPromptVersion);
        }

        article.setCurrentVersion(version);
        article.setWorkingDraft(canonicalDocument);
        article.setWorkingDraftDirty(false);

        dataManager.save(new SaveContext().saving(version, article));

        Map<String, Object> versionPayload = Map.of(
                "number", version.getNumber(),
                "reason", VersionReason.MANUAL.getId());
        eventLog.append(
                EventType.VERSION_COMMITTED,
                article.getOffice(),
                article,
                agentMembership,
                "TextVersion",
                version.getId(),
                versionPayload);
        eventLog.append(
                EventType.ARTICLE_CHANGED,
                article.getOffice(),
                article,
                agentMembership,
                null,
                null,
                Map.of("fields", List.of("currentVersion")));

        return version;
    }

    /**
     * Commits text version 1 on behalf of a membership without a current-user session (onboarding).
     */
    @Transactional
    public TextVersion commitFirstVersionAsHuman(UUID articleId, UUID membershipId) {
        Article article = dataManager.load(Article.class)
                .id(articleId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .optional()
                .orElseThrow(() -> new ArticleNotFoundException(articleId));

        if (article.getCurrentVersion() != null) {
            throw new IllegalStateException("Article already has a committed version");
        }

        String draftJson = article.getWorkingDraft();
        if (draftJson == null || draftJson.isBlank()) {
            throw new IllegalStateException("Article has no working draft to commit");
        }

        NormalizedDocument normalized = documentProcessor.normalize(draftJson);
        String canonicalDocument = documentProcessor.canonicalJson().canonicalize(normalized.document());
        String hash = documentProcessor.canonicalJson().sha256Hex(normalized.document());

        Membership committedBy = loadOfficeMembership(membershipId, article);

        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(article.getOffice());
        version.setNumber(1);
        version.setDocument(canonicalDocument);
        version.setPlainText(normalized.plainText());
        version.setHash(hash);
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(committedBy);
        version.setAuthorKind(AuthorKind.HUMAN);

        article.setCurrentVersion(version);
        article.setWorkingDraft(canonicalDocument);
        article.setWorkingDraftDirty(false);

        dataManager.save(new SaveContext().saving(version, article));

        Map<String, Object> versionPayload = Map.of(
                "number", version.getNumber(),
                "reason", VersionReason.MANUAL.getId());
        eventLog.append(
                EventType.VERSION_COMMITTED,
                article.getOffice(),
                article,
                committedBy,
                "TextVersion",
                version.getId(),
                versionPayload);
        eventLog.append(
                EventType.ARTICLE_CHANGED,
                article.getOffice(),
                article,
                committedBy,
                null,
                null,
                Map.of("fields", List.of("currentVersion")));

        return version;
    }

    /**
     * Commits agent text version 1 for a translation article (digest or explicit translation mode).
     * Idempotent when a version already exists.
     */
    @Transactional
    public TextVersion commitAgentFirstTranslationVersion(
            UUID articleId,
            String normalizedDocumentJson,
            @Nullable String model,
            @Nullable UUID promptVersionId,
            UUID agentMembershipId) {
        Article article = dataManager.load(Article.class)
                .id(articleId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .optional()
                .orElseThrow(() -> new ArticleNotFoundException(articleId));

        if (!isTranslationArticle(article)) {
            throw new IllegalStateException("Article is not a translation: " + articleId);
        }
        TextVersion existing = article.getCurrentVersion();
        if (existing != null) {
            return existing;
        }

        return saveAgentTranslationVersion(
                article,
                normalizedDocumentJson,
                model,
                promptVersionId,
                agentMembershipId,
                1,
                null);
    }

    /**
     * Commits the next agent translation revision. Idempotent per external job id recorded on the version event.
     */
    @Transactional
    public TextVersion commitAgentTranslationRevision(
            UUID articleId,
            String normalizedDocumentJson,
            @Nullable String model,
            @Nullable UUID promptVersionId,
            UUID agentMembershipId,
            String externalJobId) {
        Article article = dataManager.load(Article.class)
                .id(articleId)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .optional()
                .orElseThrow(() -> new ArticleNotFoundException(articleId));

        if (!isTranslationArticle(article)) {
            throw new IllegalStateException("Article is not a translation: " + articleId);
        }
        TextVersion current = article.getCurrentVersion();
        if (current == null) {
            throw new IllegalStateException("Article has no committed version: " + articleId);
        }
        if (revisionAlreadyCommittedForJob(articleId, externalJobId)) {
            return current;
        }

        int nextNumber = nextVersionNumber(article);
        return saveAgentTranslationVersion(
                article,
                normalizedDocumentJson,
                model,
                promptVersionId,
                agentMembershipId,
                nextNumber,
                externalJobId);
    }

    private TextVersion saveAgentTranslationVersion(
            Article article,
            String normalizedDocumentJson,
            @Nullable String model,
            @Nullable UUID promptVersionId,
            UUID agentMembershipId,
            int versionNumber,
            @Nullable String externalJobId) {
        NormalizedDocument normalized = documentProcessor.normalize(normalizedDocumentJson);
        String canonicalDocument = documentProcessor.canonicalJson().canonicalize(normalized.document());
        String hash = documentProcessor.canonicalJson().sha256Hex(normalized.document());

        Membership agentMembership = loadOfficeMembership(agentMembershipId, article);

        TextVersion previousVersion = article.getCurrentVersion();

        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(article);
        version.setOffice(article.getOffice());
        version.setNumber(versionNumber);
        version.setDocument(canonicalDocument);
        version.setPlainText(normalized.plainText());
        version.setHash(hash);
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(agentMembership);
        version.setAuthorKind(AuthorKind.AGENT);
        version.setModel(model);
        if (promptVersionId != null) {
            dataManager.load(PromptVersion.class).id(promptVersionId).optional().ifPresent(version::setPromptVersion);
        }

        article.setCurrentVersion(version);
        article.setWorkingDraft(canonicalDocument);
        article.setWorkingDraftDirty(false);

        applyTitleFromDocument(article, normalized.document());

        dataManager.save(new SaveContext().saving(version, article));

        if (previousVersion != null) {
            findingReanchorService.reanchorOnCommit(article, previousVersion, version);
        }

        Map<String, Object> versionPayload = new HashMap<>();
        versionPayload.put("number", version.getNumber());
        versionPayload.put("reason", VersionReason.MANUAL.getId());
        if (externalJobId != null && !externalJobId.isBlank()) {
            versionPayload.put(TranslationReviseJobIdempotency.PAYLOAD_EXTERNAL_JOB_ID, externalJobId);
        }
        eventLog.append(
                EventType.VERSION_COMMITTED,
                article.getOffice(),
                article,
                agentMembership,
                "TextVersion",
                version.getId(),
                versionPayload);
        eventLog.append(
                EventType.ARTICLE_CHANGED,
                article.getOffice(),
                article,
                agentMembership,
                null,
                null,
                Map.of("fields", List.of("currentVersion")));

        return version;
    }

    private boolean revisionAlreadyCommittedForJob(UUID articleId, String externalJobId) {
        List<com.digitilius.editoriallab.entity.Event> events = dataManager.load(com.digitilius.editoriallab.entity.Event.class)
                .query("select e from editlab_Event e where e.article.id = :articleId and e.type = :type "
                        + "order by e.at desc")
                .parameter("articleId", articleId)
                .parameter("type", EventType.VERSION_COMMITTED.getId())
                .list();
        for (com.digitilius.editoriallab.entity.Event event : events) {
            if (eventPayloadMatchesJob(event.getPayload(), externalJobId)) {
                return true;
            }
        }
        return false;
    }

    private boolean eventPayloadMatchesJob(@Nullable String payload, String externalJobId) {
        if (payload == null || payload.isBlank()) {
            return false;
        }
        try {
            JsonNode node = objectMapper.readTree(payload);
            JsonNode job = node.get(TranslationReviseJobIdempotency.PAYLOAD_EXTERNAL_JOB_ID);
            return job != null && job.isString() && externalJobId.equals(job.asString());
        } catch (JacksonException e) {
            return false;
        }
    }

    private static boolean isTranslationArticle(Article article) {
        return article.getTranslationMode() != null || article.getDigestItem() != null;
    }

    private void applyTitleFromDocument(Article article, JsonNode documentRoot) {
        String title = firstLevelOneHeadingText(documentRoot);
        if (title == null || title.isBlank()) {
            return;
        }
        String trimmed = title.strip();
        if (trimmed.length() > 255) {
            trimmed = trimmed.substring(0, 255);
        }
        article.setTitle(trimmed);
    }

    @Nullable
    private static String firstLevelOneHeadingText(JsonNode documentRoot) {
        JsonNode content = documentRoot.get("content");
        if (content == null || !content.isArray()) {
            return null;
        }
        for (JsonNode block : content) {
            if (block == null || !block.isObject()) {
                continue;
            }
            if (!"heading".equals(block.path("type").asString(null))) {
                continue;
            }
            JsonNode attrs = block.get("attrs");
            int level = attrs != null && attrs.has("level") ? attrs.get("level").asInt(1) : 1;
            if (level != 1) {
                continue;
            }
            String text = inlineText(block);
            if (text != null && !text.isBlank()) {
                return text;
            }
        }
        return null;
    }

    @Nullable
    private static String inlineText(JsonNode block) {
        StringBuilder out = new StringBuilder();
        appendInlineText(block.get("content"), out);
        return out.isEmpty() ? null : out.toString();
    }

    private static void appendInlineText(@Nullable JsonNode nodes, StringBuilder out) {
        if (nodes == null || !nodes.isArray()) {
            return;
        }
        for (JsonNode node : nodes) {
            if (node == null || !node.isObject()) {
                continue;
            }
            String type = node.path("type").asString(null);
            if ("text".equals(type)) {
                out.append(node.path("text").asString(""));
            } else {
                appendInlineText(node.get("content"), out);
            }
        }
    }

    @Transactional(readOnly = true)
    public List<TextVersion> list(UUID articleId) {
        if (dataManager.load(Article.class).id(articleId).optional().isEmpty()) {
            throw new ArticleNotFoundException(articleId);
        }
        return dataManager.load(TextVersion.class)
                .query("select tv from editlab_TextVersion tv where tv.article.id = :articleId")
                .parameter("articleId", articleId)
                .sort(Sort.by(Sort.Direction.DESC, "number"))
                .list();
    }

    @Transactional(readOnly = true)
    public Optional<TextVersion> get(UUID versionId) {
        return dataManager.load(TextVersion.class).id(versionId).optional();
    }

    @Transactional(readOnly = true)
    public VersionDiffResult diff(UUID fromVersionId, UUID toVersionId) {
        TextVersion fromVersion = dataManager.load(TextVersion.class).id(fromVersionId).optional()
                .orElseThrow(() -> new VersionNotFoundException(fromVersionId));
        TextVersion toVersion = dataManager.load(TextVersion.class).id(toVersionId).optional()
                .orElseThrow(() -> new VersionNotFoundException(toVersionId));

        UUID fromArticleId = fromVersion.getArticle().getId();
        UUID toArticleId = toVersion.getArticle().getId();
        if (!Objects.equals(fromArticleId, toArticleId)) {
            throw new IllegalArgumentException("Versions belong to different articles");
        }

        AuthorKind newerAuthorKind = toVersion.getNumber() >= fromVersion.getNumber()
                ? toVersion.getAuthorKind()
                : fromVersion.getAuthorKind();

        JsonNode fromDoc = parseDocument(fromVersion.getDocument());
        JsonNode toDoc = parseDocument(toVersion.getDocument());
        List<String> fromOrder = topLevelBlockIds(fromDoc);
        List<String> toOrder = topLevelBlockIds(toDoc);
        Map<String, JsonNode> fromBlocks = topLevelBlocksById(fromDoc);
        Map<String, JsonNode> toBlocks = topLevelBlocksById(toDoc);

        List<String> orderedIds = buildDiffBlockOrder(fromOrder, toOrder);
        List<VersionDiffResult.BlockChange> changes = new ArrayList<>();
        for (String blockId : orderedIds) {
            boolean inFrom = fromBlocks.containsKey(blockId);
            boolean inTo = toBlocks.containsKey(blockId);
            if (inTo && !inFrom) {
                changes.add(new VersionDiffResult.BlockChange(
                        blockId, VersionDiffResult.Change.ADDED, newerAuthorKind));
            } else if (inFrom && !inTo) {
                changes.add(new VersionDiffResult.BlockChange(
                        blockId, VersionDiffResult.Change.REMOVED, null));
            } else if (inFrom) {
                String fromCanonical = documentProcessor.canonicalJson().canonicalize(fromBlocks.get(blockId));
                String toCanonical = documentProcessor.canonicalJson().canonicalize(toBlocks.get(blockId));
                if (fromCanonical.equals(toCanonical)) {
                    changes.add(new VersionDiffResult.BlockChange(
                            blockId, VersionDiffResult.Change.UNCHANGED, null));
                } else {
                    changes.add(new VersionDiffResult.BlockChange(
                            blockId, VersionDiffResult.Change.CHANGED, newerAuthorKind));
                }
            }
        }

        return new VersionDiffResult(fromVersionId, toVersionId, List.copyOf(changes));
    }

    private static List<String> buildDiffBlockOrder(List<String> fromOrder, List<String> toOrder) {
        Set<String> toSet = new HashSet<>(toOrder);
        List<String> removedInFromOrder = fromOrder.stream().filter(id -> !toSet.contains(id)).toList();
        Map<String, String> predecessor = new LinkedHashMap<>();
        String prev = null;
        for (String id : fromOrder) {
            predecessor.put(id, prev);
            prev = id;
        }

        List<String> output = new ArrayList<>();
        Set<String> placed = new HashSet<>();

        class Placer {
            void place(String id) {
                if (id == null || !placed.add(id)) {
                    return;
                }
                output.add(id);
                for (String removedId : removedInFromOrder) {
                    if (id.equals(predecessor.get(removedId))) {
                        place(removedId);
                    }
                }
            }
        }
        Placer placer = new Placer();

        for (String removedId : removedInFromOrder) {
            if (predecessor.get(removedId) == null) {
                placer.place(removedId);
            }
        }
        for (String toId : toOrder) {
            placer.place(toId);
        }
        for (String removedId : removedInFromOrder) {
            placer.place(removedId);
        }
        return output;
    }

    private JsonNode parseDocument(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JacksonException e) {
            throw new IllegalStateException("Stored version document is invalid JSON", e);
        }
    }

    private static List<String> topLevelBlockIds(JsonNode docRoot) {
        List<String> ids = new ArrayList<>();
        JsonNode content = docRoot.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode block : content) {
                String blockId = topLevelBlockId(block);
                if (blockId != null) {
                    ids.add(blockId);
                }
            }
        }
        return ids;
    }

    private static Map<String, JsonNode> topLevelBlocksById(JsonNode docRoot) {
        Map<String, JsonNode> blocks = new HashMap<>();
        JsonNode content = docRoot.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode block : content) {
                String blockId = topLevelBlockId(block);
                if (blockId != null) {
                    blocks.put(blockId, block);
                }
            }
        }
        return blocks;
    }

    @Nullable
    private static String topLevelBlockId(JsonNode block) {
        if (block == null || !block.isObject()) {
            return null;
        }
        JsonNode attrs = block.get("attrs");
        if (attrs != null && attrs.isObject()) {
            JsonNode id = attrs.get("blockId");
            if (id != null && id.isString()) {
                return id.asString();
            }
        }
        return null;
    }

    private int nextVersionNumber(Article article) {
        // A translation return stores the editor note as a HANDOVER version without moving the
        // current-version pointer, so the next number must follow the highest stored number.
        Integer maxNumber = dataManager.loadValue(
                        "select max(v.number) from editlab_TextVersion v where v.article.id = :id",
                        Integer.class)
                .parameter("id", article.getId())
                .optional()
                .orElse(null);
        if (maxNumber != null) {
            return maxNumber + 1;
        }
        TextVersion current = article.getCurrentVersion();
        return current == null ? 1 : current.getNumber() + 1;
    }

    private static AuthorKind authorKindForUser(User user) {
        UserKind kind = user.getKind();
        if (kind == null || kind == UserKind.HUMAN) {
            return AuthorKind.HUMAN;
        }
        if (kind == UserKind.AGENT) {
            return AuthorKind.AGENT;
        }
        AuthorKind mapped = AuthorKind.fromId(kind.getId());
        return mapped == null ? AuthorKind.HUMAN : mapped;
    }

    private static void validateHandover(VersionReason reason,
                                         @Nullable UUID handoverFromMembershipId,
                                         @Nullable UUID handoverToMembershipId,
                                         Article article) {
        if (reason == VersionReason.HANDOVER) {
            if (handoverFromMembershipId == null || handoverToMembershipId == null) {
                throw new IllegalArgumentException(
                        "Handover commit requires both handoverFromMembershipId and handoverToMembershipId");
            }
            return;
        }
        if (handoverFromMembershipId != null || handoverToMembershipId != null) {
            throw new IllegalArgumentException("Manual commit must not include handover membership ids");
        }
    }

    private Membership loadOfficeMembership(@Nullable UUID membershipId, Article article) {
        if (membershipId == null) {
            throw new IllegalArgumentException("Handover membership id is required");
        }
        Membership membership = dataManager.load(Membership.class).id(membershipId).optional()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Membership not found: " + membershipId));
        UUID articleOfficeId = article.getOffice().getId();
        if (membership.getOffice() == null || !Objects.equals(articleOfficeId, membership.getOffice().getId())) {
            throw new IllegalArgumentException("Handover membership does not belong to the article office");
        }
        return membership;
    }

    @Nullable
    private static String trimComment(@Nullable String comment) {
        if (comment == null) {
            return null;
        }
        String trimmed = comment.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_COMMENT_LENGTH) {
            throw new IllegalArgumentException("Comment exceeds " + MAX_COMMENT_LENGTH + " characters");
        }
        return trimmed;
    }
}