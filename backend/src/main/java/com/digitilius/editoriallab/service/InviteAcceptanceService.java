// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.api.error.ApiException;
import com.digitilius.editoriallab.api.error.ErrorCode;
import com.digitilius.editoriallab.api.invite.PublicInviteStatus;
import com.digitilius.editoriallab.config.OnboardingInviteProperties;
import com.digitilius.editoriallab.conversion.MarkdownPasteConverter;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.entity.InviteRedemption;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.OnboardingState;
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.UserKind;
import com.digitilius.editoriallab.entity.WorkMode;
import com.digitilius.editoriallab.process.ArticleProcessStarter;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.SaveContext;
import io.jmix.core.TimeSource;
import io.jmix.core.security.SystemAuthenticator;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service("editlab_InviteAcceptanceService")
public class InviteAcceptanceService {

    private static final Logger log = LoggerFactory.getLogger(InviteAcceptanceService.class);

    private static final String DEMO_ARTICLE_TITLE = "Пример: как редактор видит замечания";
    private static final String DEMO_MARKDOWN_RESOURCE = "onboarding/demo-article.ru.md";
    private static final int OFFICE_NAME_MAX_LENGTH = 255;
    private static final int SLUG_COLLISION_RETRIES = 10;

    private static final SecureRandom SLUG_RANDOM = new SecureRandom();

    private final DataManager dataManager;
    private final PasswordEncoder passwordEncoder;
    private final JmixMembershipRoleAssignments membershipRoleAssignments;
    private final OnboardingInviteProperties onboardingProperties;
    private final MarkdownPasteConverter markdownPasteConverter;
    private final DocumentProcessor documentProcessor;
    private final VersionService versionService;
    private final ArticleProcessStarter articleProcessStarter;
    private final CheckRunService checkRunService;
    private final SystemAuthenticator systemAuthenticator;
    private final TimeSource timeSource;

    public InviteAcceptanceService(DataManager dataManager,
                                   PasswordEncoder passwordEncoder,
                                   JmixMembershipRoleAssignments membershipRoleAssignments,
                                   OnboardingInviteProperties onboardingProperties,
                                   MarkdownPasteConverter markdownPasteConverter,
                                   DocumentProcessor documentProcessor,
                                   VersionService versionService,
                                   ArticleProcessStarter articleProcessStarter,
                                   CheckRunService checkRunService,
                                   SystemAuthenticator systemAuthenticator,
                                   TimeSource timeSource) {
        this.dataManager = dataManager;
        this.passwordEncoder = passwordEncoder;
        this.membershipRoleAssignments = membershipRoleAssignments;
        this.onboardingProperties = onboardingProperties;
        this.markdownPasteConverter = markdownPasteConverter;
        this.documentProcessor = documentProcessor;
        this.versionService = versionService;
        this.articleProcessStarter = articleProcessStarter;
        this.checkRunService = checkRunService;
        this.systemAuthenticator = systemAuthenticator;
        this.timeSource = timeSource;
    }

    @Transactional(readOnly = true)
    public PublicInviteStatus resolvePublicStatus(String token) {
        return systemAuthenticator.withSystem(() -> {
            Optional<Invite> invite = loadInviteByToken(token);
            if (invite.isEmpty()) {
                return PublicInviteStatus.NOT_FOUND;
            }
            return toPublicStatus(invite.get(), OffsetDateTime.now());
        });
    }

    @Transactional
    public AcceptInviteResult accept(String token, String name, String email, String rawPassword) {
        return systemAuthenticator.withSystem(() -> acceptInSystemContext(token, name, email, rawPassword));
    }

    private AcceptInviteResult acceptInSystemContext(String token, String name, String email, String rawPassword) {
        OffsetDateTime now = timeSource.now().toOffsetDateTime();

        Invite invite = dataManager.load(Invite.class)
                .query("select i from editlab_Invite i where i.token = :token")
                .parameter("token", token)
                .lockMode(LockModeType.PESSIMISTIC_WRITE)
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE)
                        .add("modelConnection", modelPlan -> modelPlan.addFetchPlan(FetchPlan.BASE)))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, ErrorCode.NOT_FOUND, "Invite not found"));

        ensureRedeemable(invite, now);

        String trimmedName = name == null ? "" : name.trim();
        if (trimmedName.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "name is required");
        }

        String normalizedEmail = normalizeEmail(email);
        if (normalizedEmail.length() > 64) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION, "email must be at most 64 characters");
        }

        if (userExists(normalizedEmail)) {
            throw new ApiException(HttpStatus.CONFLICT, ErrorCode.CONFLICT,
                    "A user with this email already exists");
        }

        User user = dataManager.create(User.class);
        user.setUsername(normalizedEmail);
        user.setEmail(normalizedEmail);
        user.setFirstName(trimmedName);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setActive(true);
        user.setKind(UserKind.HUMAN);
        user.setOnboardingState(OnboardingState.PENDING);

        EditorialOffice office = dataManager.create(EditorialOffice.class);
        office.setName(truncateOfficeName("Редакция " + trimmedName));
        office.setSlug(generateUniqueSlug());
        office.setStatus(EditorialOfficeStatus.ACTIVE);
        office.setMonthlyLimitRub(invite.getMonthlyLimitRub() != null
                ? invite.getMonthlyLimitRub()
                : onboardingProperties.getDefaultMonthlyLimitRub());
        office.setWorkMode(invite.getDefaultWorkMode() != null ? invite.getDefaultWorkMode() : WorkMode.SOLO);
        office.setCreatedFromInvite(invite);

        user.setDefaultOffice(office);

        Membership membership = dataManager.create(Membership.class);
        membership.setUser(user);
        membership.setOffice(office);
        membership.setRole(MembershipRole.EDITOR);
        membership.setActive(true);

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setEnabledChecks("typography,style");
        settings.setDefaultModelConnection(resolveDefaultModelConnection(invite.getModelConnection()));

        Article article = createDemoArticle(office, membership);

        int usedCount = invite.getUsedCount() == null ? 0 : invite.getUsedCount();
        invite.setUsedCount(usedCount + 1);

        InviteRedemption redemption = dataManager.create(InviteRedemption.class);
        redemption.setInvite(invite);
        redemption.setUser(user);
        redemption.setOffice(office);
        redemption.setRedeemedAt(now);

        SaveContext saveContext = new SaveContext()
                .saving(user, office, membership, settings, article, invite, redemption);
        membershipRoleAssignments.addTo(saveContext, normalizedEmail, MembershipRole.EDITOR);

        var saved = dataManager.save(saveContext);
        Article savedArticle = saved.get(article);
        Membership savedMembership = saved.get(membership);
        EditorialOffice savedOffice = saved.get(office);

        versionService.commitFirstVersionAsHuman(savedArticle.getId(), savedMembership.getId());

        EditorialOffice officeWithDemo = dataManager.load(EditorialOffice.class).id(savedOffice.getId()).one();
        officeWithDemo.setDemoArticle(dataManager.getReference(Article.class, savedArticle.getId()));
        dataManager.save(officeWithDemo);

        articleProcessStarter.startAfterCommit(savedArticle.getId());

        final UUID articleId = savedArticle.getId();
        final UUID membershipId = savedMembership.getId();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                systemAuthenticator.withSystem(() -> {
                    try {
                        checkRunService.enqueue(
                                articleId,
                                List.of(CheckType.TYPOGRAPHY, CheckType.STYLE),
                                RunScope.FULL,
                                false,
                                membershipId);
                    } catch (Exception ex) {
                        log.warn("Post-invite check enqueue failed for article {}", articleId, ex);
                    }
                    return null;
                });
            }
        });

        User savedUser = saved.get(user);
        return new AcceptInviteResult(
                normalizedEmail,
                savedUser.getId(),
                savedOffice.getId(),
                savedMembership.getId(),
                savedArticle.getId());
    }

    private Article createDemoArticle(EditorialOffice office, Membership membership) {
        String markdown = loadDemoMarkdown();
        String rawJson = markdownPasteConverter.toDocumentJson(markdown);
        NormalizedDocument normalized = documentProcessor.normalize(rawJson);

        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle(DEMO_ARTICLE_TITLE);
        article.setState(ArticleState.DRAFT);
        article.setAuthor(membership);
        article.setCurrentAssignee(membership);
        article.setSource(ArticleSource.PASTE);
        article.setWorkingDraft(normalized.json());
        article.setWorkingDraftDirty(false);
        article.setDraftRevision(0);
        return article;
    }

    private String loadDemoMarkdown() {
        try {
            return new ClassPathResource(DEMO_MARKDOWN_RESOURCE).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Missing onboarding demo article resource", ex);
        }
    }

    private ModelConnection resolveDefaultModelConnection(ModelConnection fromInvite) {
        if (fromInvite == null || fromInvite.getId() == null) {
            return null;
        }
        ModelConnection loaded = dataManager.load(ModelConnection.class)
                .id(fromInvite.getId())
                .fetchPlan(fp -> fp.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .optional()
                .orElse(null);
        if (loaded == null || loaded.getOffice() != null || !Boolean.TRUE.equals(loaded.getActive())) {
            return null;
        }
        return loaded;
    }

    private boolean userExists(String normalizedEmail) {
        return dataManager.load(User.class)
                .query("select u from editlab_User u "
                        + "where lower(u.email) = :email or u.username = :email")
                .parameter("email", normalizedEmail)
                .maxResults(1)
                .optional()
                .isPresent();
    }

    private void ensureRedeemable(Invite invite, OffsetDateTime now) {
        if (Boolean.FALSE.equals(invite.getActive())) {
            throw new InviteNotAvailableException("Invite is disabled");
        }
        if (invite.getExpiresAt() != null && now.isAfter(invite.getExpiresAt())) {
            throw new InviteNotAvailableException("Invite has expired");
        }
        int used = invite.getUsedCount() == null ? 0 : invite.getUsedCount();
        int max = invite.getMaxUses() == null ? 1 : invite.getMaxUses();
        if (used >= max) {
            throw new InviteNotAvailableException("Invite is exhausted");
        }
    }

    private PublicInviteStatus toPublicStatus(Invite invite, OffsetDateTime now) {
        if (Boolean.FALSE.equals(invite.getActive())) {
            return PublicInviteStatus.DISABLED;
        }
        if (invite.getExpiresAt() != null && now.isAfter(invite.getExpiresAt())) {
            return PublicInviteStatus.EXPIRED;
        }
        int used = invite.getUsedCount() == null ? 0 : invite.getUsedCount();
        int max = invite.getMaxUses() == null ? 1 : invite.getMaxUses();
        if (used >= max) {
            return PublicInviteStatus.EXHAUSTED;
        }
        return PublicInviteStatus.VALID;
    }

    private Optional<Invite> loadInviteByToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return dataManager.load(Invite.class)
                .query("select i from editlab_Invite i where i.token = :token")
                .parameter("token", token)
                .optional();
    }

    static String normalizeEmail(String email) {
        if (email == null) {
            return "";
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    static String truncateOfficeName(String name) {
        if (name == null || name.length() <= OFFICE_NAME_MAX_LENGTH) {
            return name;
        }
        return name.substring(0, OFFICE_NAME_MAX_LENGTH);
    }

    private String generateUniqueSlug() {
        for (int attempt = 0; attempt < SLUG_COLLISION_RETRIES; attempt++) {
            String slug = "office-" + randomHex(8);
            boolean taken = dataManager.loadValue(
                            "select count(o) from editlab_EditorialOffice o where o.slug = :slug",
                            Long.class)
                    .parameter("slug", slug)
                    .optional()
                    .orElse(0L) > 0;
            if (!taken) {
                return slug;
            }
        }
        throw new IllegalStateException("Could not allocate a unique editorial office slug");
    }

    private static String randomHex(int hexChars) {
        byte[] bytes = new byte[(hexChars + 1) / 2];
        SLUG_RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(hexChars);
        for (int i = 0; i < hexChars; i++) {
            int nibble = (bytes[i / 2] >> ((1 - (i % 2)) * 4)) & 0xF;
            sb.append(Integer.toHexString(nibble));
        }
        return sb.toString();
    }

    public record AcceptInviteResult(String username, UUID userId, UUID officeId, UUID membershipId, UUID demoArticleId) {
    }
}