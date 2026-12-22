// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import com.digitilius.editoriallab.security.IsolationRole;
import com.digitilius.editoriallab.security.MemberRole;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.SystemAuthenticator;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import io.jmix.security.role.assignment.RoleAssignmentRoleType;
import io.jmix.securitydata.entity.RoleAssignmentEntity;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class Step61WriterEntitiesTest {

    private static final String SAMPLE_HASH = "d".repeat(64);

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    SystemAuthenticator systemAuthenticator;

    EditorialOffice officeA;
    EditorialOffice officeB;
    Membership membershipA;
    Membership membershipB;
    Article articleA;
    Article articleB;
    User memberOnlyA;
    RoleAssignmentEntity memberRoleAssignment;
    RoleAssignmentEntity isolationRoleAssignment;
    SourceDocument urlSource;
    SourceDocument noteSource;
    ChatMessage humanMessage;
    ChatMessage agentMessage;
    Prompt prompt;
    PromptVersion promptVersion;
    Membership isolatedMembership;

    @Test
    void savesAndLoadsSourceDocumentsAndChatMessages() {
        seedArticleAWithPrompt();
        OffsetDateTime addedAt = OffsetDateTime.parse("2026-01-15T10:00:00+03:00");
        OffsetDateTime messageAt = OffsetDateTime.parse("2026-01-15T11:30:00+03:00");

        urlSource = dataManager.create(SourceDocument.class);
        urlSource.setArticle(articleA);
        urlSource.setOffice(officeA);
        urlSource.setKind(SourceDocumentKind.URL);
        urlSource.setUrl("https://example.com/source");
        urlSource.setTitle("Example page");
        urlSource.setText("extracted url text");
        urlSource.setAddedBy(membershipA);
        urlSource.setAddedAt(addedAt);
        urlSource = dataManager.save(urlSource);

        noteSource = dataManager.create(SourceDocument.class);
        noteSource.setArticle(articleA);
        noteSource.setOffice(officeA);
        noteSource.setKind(SourceDocumentKind.NOTE);
        noteSource.setTitle("Background note");
        noteSource.setText("note body");
        noteSource.setAddedBy(membershipA);
        noteSource.setAddedAt(addedAt);
        noteSource = dataManager.save(noteSource);

        humanMessage = dataManager.create(ChatMessage.class);
        humanMessage.setArticle(articleA);
        humanMessage.setOffice(officeA);
        humanMessage.setAuthorKind(AuthorKind.HUMAN);
        humanMessage.setMembership(membershipA);
        humanMessage.setText("Human draft instruction");
        humanMessage.setAt(messageAt);
        humanMessage = dataManager.save(humanMessage);

        UUID findingId = UUID.randomUUID();
        agentMessage = dataManager.create(ChatMessage.class);
        agentMessage.setArticle(articleA);
        agentMessage.setOffice(officeA);
        agentMessage.setAuthorKind(AuthorKind.AGENT);
        agentMessage.setText("Agent proposal");
        agentMessage.setBlockRefs("[\"blk-1\"]");
        agentMessage.setFindingRefs("[\"" + findingId + "\"]");
        agentMessage.setProposedChange("{\"op\":\"replace\"}");
        agentMessage.setProposalStatus(ProposalStatus.OPEN);
        agentMessage.setInterrupted(false);
        agentMessage.setPromptVersion(promptVersion);
        agentMessage.setAt(messageAt.plusMinutes(1));
        agentMessage = dataManager.save(agentMessage);

        SourceDocument loadedUrl = dataManager.load(SourceDocument.class).id(urlSource.getId()).one();
        SourceDocument loadedNote = dataManager.load(SourceDocument.class).id(noteSource.getId()).one();
        ChatMessage loadedHuman = dataManager.load(ChatMessage.class).id(humanMessage.getId()).one();
        ChatMessage loadedAgent = dataManager.load(ChatMessage.class).id(agentMessage.getId()).one();

        assertThat(loadedUrl.getKind()).isEqualTo(SourceDocumentKind.URL);
        assertThat(loadedUrl.getUrl()).isEqualTo("https://example.com/source");
        assertThat(loadedUrl.getAddedBy().getId()).isEqualTo(membershipA.getId());
        assertThat(loadedUrl.getAddedAt()).isEqualTo(addedAt);

        assertThat(loadedNote.getKind()).isEqualTo(SourceDocumentKind.NOTE);
        assertThat(loadedNote.getText()).isEqualTo("note body");

        assertThat(loadedHuman.getMembership().getId()).isEqualTo(membershipA.getId());
        assertThat(loadedHuman.getAt()).isEqualTo(messageAt);

        assertThat(loadedAgent.getMembership()).isNull();
        assertThat(loadedAgent.getPromptVersion().getId()).isEqualTo(promptVersion.getId());
        assertThat(loadedAgent.getBlockRefs()).isEqualTo("[\"blk-1\"]");
        assertThat(loadedAgent.getFindingRefs()).contains(findingId.toString());
        assertThat(loadedAgent.getProposedChange()).isEqualTo("{\"op\":\"replace\"}");
        assertThat(loadedAgent.getProposalStatus()).isEqualTo(ProposalStatus.OPEN);
    }

    @Test
    void enumIdsMatchOpenApiLiterals() {
        assertThat(SourceDocumentKind.fromId("url")).isEqualTo(SourceDocumentKind.URL);
        assertThat(SourceDocumentKind.fromId("file")).isEqualTo(SourceDocumentKind.FILE);
        assertThat(SourceDocumentKind.fromId("note")).isEqualTo(SourceDocumentKind.NOTE);
        assertThat(SourceDocumentKind.fromId("transcript")).isEqualTo(SourceDocumentKind.TRANSCRIPT);
        assertThat(SourceDocumentKind.TRANSCRIPT.getId()).isEqualTo("transcript");

        assertThat(ProposalStatus.fromId("open")).isEqualTo(ProposalStatus.OPEN);
        assertThat(ProposalStatus.fromId("accepted")).isEqualTo(ProposalStatus.ACCEPTED);
        assertThat(ProposalStatus.fromId("rejected")).isEqualTo(ProposalStatus.REJECTED);
        assertThat(ProposalStatus.ACCEPTED.getId()).isEqualTo("accepted");
    }

    @Test
    void memberSeesOnlyOfficeWithActiveMembership() {
        seedTwoOfficesWithSources();
        assignMemberIsolationRoles(memberOnlyA);

        List<UUID> sourceOfficeIds = systemAuthenticator.withUser(memberOnlyA.getUsername(),
                () -> dataManager.load(SourceDocument.class).all().list().stream()
                        .map(sd -> sd.getOffice().getId())
                        .distinct()
                        .toList());
        List<UUID> chatOfficeIds = systemAuthenticator.withUser(memberOnlyA.getUsername(),
                () -> dataManager.load(ChatMessage.class).all().list().stream()
                        .map(cm -> cm.getOffice().getId())
                        .distinct()
                        .toList());

        assertThat(sourceOfficeIds).containsExactly(officeA.getId());
        assertThat(chatOfficeIds).containsExactly(officeA.getId());
    }

    @Test
    void articleDeleteRequiresRemovingChildrenFirst() {
        seedArticleAWithPrompt();
        urlSource = saveMinimalSource(articleA, officeA, membershipA, SourceDocumentKind.URL, "FK source");

        final Article articleWithChildren = dataManager.load(Article.class).id(articleA.getId()).one();
        assertThatThrownBy(() -> dataManager.save(new SaveContext().removing(articleWithChildren)))
                .isInstanceOf(RuntimeException.class);

    }

    @Test
    void proposalStatusCanBeUpdated() {
        seedArticleAWithPrompt();
        humanMessage = dataManager.create(ChatMessage.class);
        humanMessage.setArticle(articleA);
        humanMessage.setOffice(officeA);
        humanMessage.setAuthorKind(AuthorKind.AGENT);
        humanMessage.setText("Proposal");
        humanMessage.setProposalStatus(ProposalStatus.OPEN);
        humanMessage.setAt(OffsetDateTime.now());
        humanMessage = dataManager.save(humanMessage);

        humanMessage.setProposalStatus(ProposalStatus.ACCEPTED);
        humanMessage = dataManager.save(humanMessage);

        ChatMessage loaded = dataManager.load(ChatMessage.class).id(humanMessage.getId()).one();
        assertThat(loaded.getProposalStatus()).isEqualTo(ProposalStatus.ACCEPTED);
    }

    private void seedArticleAWithPrompt() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        officeA = dataManager.create(EditorialOffice.class);
        officeA.setName("Writer office A");
        officeA.setSlug("writer-a-" + System.nanoTime());
        officeA = dataManager.save(officeA);

        membershipA = dataManager.create(Membership.class);
        membershipA.setUser(admin);
        membershipA.setOffice(officeA);
        membershipA.setRole(MembershipRole.AUTHOR);
        membershipA = dataManager.save(membershipA);

        articleA = dataManager.create(Article.class);
        articleA.setOffice(officeA);
        articleA.setTitle("Writer article A");
        articleA.setAuthor(membershipA);
        articleA.setSource(ArticleSource.PASTE);
        articleA = dataManager.save(articleA);

        TextVersion version = dataManager.create(TextVersion.class);
        version.setArticle(articleA);
        version.setOffice(officeA);
        version.setNumber(1);
        version.setDocument("{}");
        version.setPlainText("plain");
        version.setHash(SAMPLE_HASH);
        version.setReason(VersionReason.MANUAL);
        version.setCommittedBy(membershipA);
        version = dataManager.save(version);
        articleA.setCurrentVersion(version);
        articleA = dataManager.save(articleA);

        prompt = dataManager.create(Prompt.class);
        prompt.setCode("writer.step61");
        prompt.setPurpose(PromptPurpose.CHECK);
        prompt.setOffice(officeA);
        prompt = dataManager.save(prompt);

        promptVersion = dataManager.create(PromptVersion.class);
        promptVersion.setPrompt(prompt);
        promptVersion.setNumber(1);
        promptVersion.setText("writer prompt");
        promptVersion.setModel("gpt-test");
        promptVersion.setStatus(PromptStatus.APPROVED);
        promptVersion.setAuthor(admin);
        promptVersion = dataManager.save(promptVersion);
    }

    private void seedTwoOfficesWithSources() {
        seedArticleAWithPrompt();
        User admin = (User) userRepository.loadUserByUsername("admin");

        officeB = dataManager.create(EditorialOffice.class);
        officeB.setName("Writer office B");
        officeB.setSlug("writer-b-" + System.nanoTime());
        officeB = dataManager.save(officeB);

        membershipB = dataManager.create(Membership.class);
        membershipB.setUser(admin);
        membershipB.setOffice(officeB);
        membershipB.setRole(MembershipRole.AUTHOR);
        membershipB = dataManager.save(membershipB);

        articleB = dataManager.create(Article.class);
        articleB.setOffice(officeB);
        articleB.setTitle("Writer article B");
        articleB.setAuthor(membershipB);
        articleB.setSource(ArticleSource.PASTE);
        articleB = dataManager.save(articleB);

        urlSource = saveMinimalSource(articleA, officeA, membershipA, SourceDocumentKind.URL, "Office A source");
        saveMinimalSource(articleB, officeB, membershipB, SourceDocumentKind.NOTE, "Office B source");

        humanMessage = dataManager.create(ChatMessage.class);
        humanMessage.setArticle(articleA);
        humanMessage.setOffice(officeA);
        humanMessage.setAuthorKind(AuthorKind.HUMAN);
        humanMessage.setMembership(membershipA);
        humanMessage.setText("A message");
        humanMessage.setAt(OffsetDateTime.now());
        humanMessage = dataManager.save(humanMessage);

        ChatMessage messageB = dataManager.create(ChatMessage.class);
        messageB.setArticle(articleB);
        messageB.setOffice(officeB);
        messageB.setAuthorKind(AuthorKind.HUMAN);
        messageB.setMembership(membershipB);
        messageB.setText("B message");
        messageB.setAt(OffsetDateTime.now());
        dataManager.save(messageB);

        memberOnlyA = dataManager.create(User.class);
        memberOnlyA.setUsername("writer-only-a-" + System.nanoTime());
        memberOnlyA = dataManager.save(memberOnlyA);

        isolatedMembership = dataManager.create(Membership.class);
        isolatedMembership.setUser(memberOnlyA);
        isolatedMembership.setOffice(officeA);
        isolatedMembership.setRole(MembershipRole.AUTHOR);
        isolatedMembership = dataManager.save(isolatedMembership);
    }

    private void assignMemberIsolationRoles(User user) {
        memberRoleAssignment = dataManager.create(RoleAssignmentEntity.class);
        memberRoleAssignment.setUsername(user.getUsername());
        memberRoleAssignment.setRoleCode(MemberRole.CODE);
        memberRoleAssignment.setRoleType(RoleAssignmentRoleType.RESOURCE);
        memberRoleAssignment = dataManager.save(memberRoleAssignment);

        isolationRoleAssignment = dataManager.create(RoleAssignmentEntity.class);
        isolationRoleAssignment.setUsername(user.getUsername());
        isolationRoleAssignment.setRoleCode(IsolationRole.CODE);
        isolationRoleAssignment.setRoleType(RoleAssignmentRoleType.ROW_LEVEL);
        isolationRoleAssignment = dataManager.save(isolationRoleAssignment);
    }

    private SourceDocument saveMinimalSource(
            Article article,
            EditorialOffice office,
            Membership addedBy,
            SourceDocumentKind kind,
            String title
    ) {
        SourceDocument source = dataManager.create(SourceDocument.class);
        source.setArticle(article);
        source.setOffice(office);
        source.setKind(kind);
        source.setTitle(title);
        source.setAddedBy(addedBy);
        source.setAddedAt(OffsetDateTime.now());
        return dataManager.save(source);
    }

    @AfterEach
    void tearDown() {
        if (officeA != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(officeA));
            cleanupOfficeWriterData(officeA.getId());
        }
        if (officeB != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(officeB));
            cleanupOfficeWriterData(officeB.getId());
        }
        removeFresh(isolatedMembership);
        removeFresh(membershipB);
        removeFresh(membershipA);
        removeFresh(officeB);
        removeFresh(officeA);
        removeFresh(isolationRoleAssignment);
        removeFresh(memberRoleAssignment);
        removeFresh(memberOnlyA);
    }

    private void cleanupOfficeWriterData(UUID officeId) {
        removeAll(ChatMessage.class, "editlab_ChatMessage", officeId);
        removeAll(SourceDocument.class, "editlab_SourceDocument", officeId);
        dataManager.load(PromptVersion.class)
                .query("select pv from editlab_PromptVersion pv where pv.prompt.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(this::removeFresh);
        dataManager.load(Prompt.class)
                .query("select p from editlab_Prompt p where p.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(this::removeFresh);
        dataManager.load(Article.class)
                .query("select a from editlab_Article a where a.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(article -> {
                    clearCurrentVersion(article);
                    removeAll(TextVersion.class, "editlab_TextVersion", officeId);
                    removeFresh(article);
                });
    }

    private void clearCurrentVersion(Article article) {
        dataManager.load(Article.class).id(article.getId()).optional().ifPresent(reloaded -> {
            if (reloaded.getCurrentVersion() != null) {
                reloaded.setCurrentVersion(null);
                dataManager.save(reloaded);
            }
        });
    }

    private <T> void removeAll(Class<T> type, String entityName, UUID officeId) {
        dataManager.load(type)
                .query("select e from " + entityName + " e where e.office.id = :o")
                .parameter("o", officeId)
                .list()
                .forEach(this::removeFresh);
    }

    private void removeFresh(Object entity) {
        if (!(entity instanceof BasicEntity basic) || basic.getId() == null) {
            return;
        }
        dataManager.load(entity.getClass()).id(basic.getId()).optional().ifPresent(loaded ->
                dataManager.save(new SaveContext()
                        .removing(loaded)
                        .setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true)));
    }
}