// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.translation;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleState;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.DigestStatus;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.entity.TranslationMode;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.llm.LlmRequest;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import com.digitilius.editoriallab.translation.llm.PlatformTranslationPromptCatalog;
import io.jmix.core.DataManager;
import io.jmix.core.security.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
    "main.datasource.url=jdbc:hsqldb:mem:translation_draft_context_it;DB_CLOSE_DELAY=-1"
})
class TranslationDraftContextBuilderTest {

    @Autowired
    TranslationDraftContextBuilder contextBuilder;

    @Autowired
    DataManager dataManager;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    UserRepository userRepository;

    private final List<EditorialOffice> offices = new ArrayList<>();
    private final List<Dictionary> sharedDictionaries = new ArrayList<>();

    EditorialOffice office;
    Membership membership;

    @BeforeEach
    void seedOffice() {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Translation context office");
        office.setSlug("translation-ctx-" + System.nanoTime());
        office = dataManager.save(office);
        offices.add(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.EDITOR);
        membership.setActive(true);
        membership = dataManager.save(membership);
    }

    @AfterEach
    void tearDown() {
        for (EditorialOffice o : offices) {
            OfficeSettings settings = dataManager.load(OfficeSettings.class)
                    .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                    .parameter("officeId", o.getId())
                    .optional()
                    .orElse(null);
            if (settings != null) {
                settings.setGlossary(null);
                settings.setDictionaries(new ArrayList<>());
                dataManager.save(settings);
            }
        }
        for (Dictionary shared : sharedDictionaries) {
            List<DictionaryEntry> entries = dataManager.load(DictionaryEntry.class)
                    .query("select e from editlab_DictionaryEntry e where e.dictionary.id = :dictionaryId")
                    .parameter("dictionaryId", shared.getId())
                    .list();
            if (!entries.isEmpty()) {
                dataManager.remove(entries.toArray());
            }
            dataManager.load(Dictionary.class).id(shared.getId()).optional().ifPresent(dataManager::remove);
        }
        sharedDictionaries.clear();
        TestEventCleanup.prepareOfficeTeardown(dataManager, offices);
        offices.clear();
    }

    @Test
    void glossaryIncludesApprovedPendingAndNullExcludesArchivedAndUnattachedShared() throws Exception {
        Dictionary attachedShared = glossaryDictionary("Attached shared", null);
        Dictionary unattachedShared = glossaryDictionary("Unattached shared", null);
        Dictionary officeGlossary = glossaryDictionary("Office glossary", office);

        DictionaryEntry approved = entry(attachedShared, "term-a", DictionaryEntryStatus.APPROVED);
        DictionaryEntry pending = entry(attachedShared, "term-p", DictionaryEntryStatus.PENDING_REVIEW);
        DictionaryEntry nullStatus = entry(officeGlossary, "term-n", null);
        DictionaryEntry archived = entry(officeGlossary, "term-x", DictionaryEntryStatus.ARCHIVED);
        dataManager.save(approved);
        dataManager.save(pending);
        dataManager.save(nullStatus);
        dataManager.save(archived);

        OfficeSettings settings = officeSettings();
        settings.setGlossary(attachedShared);
        settings.setDictionaries(new ArrayList<>(List.of(attachedShared)));
        dataManager.save(settings);

        Article article = translationArticle(TranslationMode.FULL, null);
        TranslationOriginalTextService.ResolvedOriginal original =
                new TranslationOriginalTextService.ResolvedOriginal("Sample original text.", "https://example.com/a", "Title");

        LlmRequest<JsonNode> request = contextBuilder.buildDraftRequest(article.getId(), office.getId(), original);
        JsonNode glossary = objectMapper.readTree((String) request.vars().get("glossary"));
        String glossaryBlob = glossary.toString();
        assertThat(glossaryBlob).contains("term-a", "term-p", "term-n");
        assertThat(glossaryBlob).doesNotContain("term-x", unattachedShared.getName());
        assertThat(glossaryBlob).contains("PENDING_REVIEW", "APPROVED");
    }

    @Test
    void selectsPromptCodeStyleguideNoteAndVariableKeys() throws Exception {
        Styleguide guide = dataManager.create(Styleguide.class);
        guide.setOffice(office);
        guide.setName("Guide A");
        guide.setContent("## Tone\nFriendly");
        guide.setActive(true);
        guide = dataManager.save(guide);

        OfficeSettings settings = officeSettings();
        settings.setStyleguides(new ArrayList<>(List.of(guide)));
        dataManager.save(settings);

        Digest digest = dataManager.create(Digest.class);
        digest.setOffice(office);
        digest.setStatus(DigestStatus.SELECTION);
        digest = dataManager.save(digest);

        DigestItem fullItem = dataManager.create(DigestItem.class);
        fullItem.setDigest(digest);
        fullItem.setTitle("Digest full row");
        fullItem.setSourceUrl("https://example.com/src-full");
        fullItem.setAssistantNote("Pick full translation");
        fullItem = dataManager.save(fullItem);

        DigestItem summaryItem = dataManager.create(DigestItem.class);
        summaryItem.setDigest(digest);
        summaryItem.setTitle("Digest summary row");
        summaryItem.setSourceUrl("https://example.com/src-summary");
        summaryItem.setAssistantNote("Pick full translation");
        summaryItem = dataManager.save(summaryItem);

        Article fullArticle = translationArticle(TranslationMode.FULL, fullItem);
        Article summaryArticle = translationArticle(TranslationMode.SUMMARY, summaryItem);

        TranslationOriginalTextService.ResolvedOriginal original =
                new TranslationOriginalTextService.ResolvedOriginal("Body", "", "");

        LlmRequest<JsonNode> fullReq =
                contextBuilder.buildDraftRequest(fullArticle.getId(), office.getId(), original);
        LlmRequest<JsonNode> summaryReq =
                contextBuilder.buildDraftRequest(summaryArticle.getId(), office.getId(), original);

        assertThat(fullReq.promptCode()).isEqualTo("translation.draft.full");
        assertThat(summaryReq.promptCode()).isEqualTo("translation.draft.summary");
        assertThat(fullReq.vars().get("assistantNote")).isEqualTo("Pick full translation");
        assertThat(fullReq.vars().get("mode")).isEqualTo("full");
        assertThat(summaryReq.vars().get("mode")).isEqualTo("summary");
        assertThat((String) fullReq.vars().get("style")).contains("Friendly");

        Set<String> expected = PlatformTranslationPromptCatalog.ALL.getFirst().variableNames();
        assertThat(fullReq.vars().keySet()).isEqualTo(expected);
    }

    private Dictionary glossaryDictionary(String name, EditorialOffice owner) {
        Dictionary dictionary = dataManager.create(Dictionary.class);
        dictionary.setName(name);
        dictionary.setKind(DictionaryKind.GLOSSARY);
        dictionary.setOffice(owner);
        Dictionary saved = dataManager.save(dictionary);
        if (owner == null) {
            sharedDictionaries.add(saved);
        }
        return saved;
    }

    private DictionaryEntry entry(Dictionary dictionary, String term, DictionaryEntryStatus status) {
        DictionaryEntry entry = dataManager.create(DictionaryEntry.class);
        entry.setDictionary(dictionary);
        entry.setTerm(term);
        entry.setStatus(status);
        entry.setOffice(dictionary.getOffice());
        return entry;
    }

    private OfficeSettings officeSettings() {
        return dataManager.load(OfficeSettings.class)
                .query("select s from editlab_OfficeSettings s where s.office.id = :officeId")
                .parameter("officeId", office.getId())
                .optional()
                .orElseGet(() -> {
                    OfficeSettings created = dataManager.create(OfficeSettings.class);
                    created.setOffice(office);
                    return dataManager.save(created);
                });
    }

    private Article translationArticle(TranslationMode mode, DigestItem digestItem) {
        Article article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle("Translation article");
        article.setState(ArticleState.DRAFT);
        article.setAuthor(membership);
        article.setCurrentAssignee(membership);
        article.setTranslationMode(mode);
        article.setDigestItem(digestItem);
        article.setSourceLanguage("en");
        return dataManager.save(article);
    }
}