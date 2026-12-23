// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.article;

import com.digitilius.editoriallab.EditorialLabApplication;
import com.digitilius.editoriallab.checks.engine.CheckRunReportService;
import com.digitilius.editoriallab.document.DocumentProcessor;
import com.digitilius.editoriallab.document.NormalizedDocument;
import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleSource;
import com.digitilius.editoriallab.entity.BasicEntity;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.CheckRunStatus;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.MembershipRole;
import com.digitilius.editoriallab.entity.RunScope;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.User;
import com.digitilius.editoriallab.entity.VersionReason;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import com.digitilius.editoriallab.test_support.TestEventCleanup;
import io.jmix.core.DataManager;
import io.jmix.core.SaveContext;
import io.jmix.core.security.UserRepository;
import io.jmix.data.PersistenceHints;
import io.jmix.flowui.ViewNavigators;
import io.jmix.flowui.component.combobox.JmixComboBox;
import io.jmix.flowui.component.grid.DataGrid;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.testassist.FlowuiTestAssistConfiguration;
import io.jmix.flowui.testassist.UiTest;
import io.jmix.flowui.testassist.UiTestUtils;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@UiTest
@SpringBootTest(classes = {EditorialLabApplication.class, FlowuiTestAssistConfiguration.class})
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
class ArticleAdminViewsUiTest {

    static final String FAILED_BLOCK_ID = "ui715.failed.block";

    @Autowired
    ViewNavigators viewNavigators;

    @Autowired
    DataManager dataManager;

    @Autowired
    UserRepository userRepository;

    @Autowired
    DocumentProcessor documentProcessor;

    @Autowired
    CheckRunReportService reportService;

    EditorialOffice office;
    Membership membership;
    Article article;
    TextVersion version;
    CheckRun checkRun;
    String seededTitle;

    @BeforeEach
    void seed() throws IOException {
        User admin = (User) userRepository.loadUserByUsername("admin");
        office = dataManager.create(EditorialOffice.class);
        office.setName("Article admin UI office");
        office.setSlug("article-admin-ui-" + System.nanoTime());
        office = dataManager.save(office);

        membership = dataManager.create(Membership.class);
        membership.setUser(admin);
        membership.setOffice(office);
        membership.setRole(MembershipRole.AUTHOR);
        membership = dataManager.save(membership);

        seededTitle = "Article admin UI " + System.nanoTime();
        article = dataManager.create(Article.class);
        article.setOffice(office);
        article.setTitle(seededTitle);
        article.setAuthor(membership);
        article.setSource(ArticleSource.PASTE);
        article = dataManager.save(article);

        try (InputStream in = getClass().getResourceAsStream("/documents/document-example.json")) {
            String json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            NormalizedDocument normalized = documentProcessor.normalize(json);
            version = dataManager.create(TextVersion.class);
            version.setArticle(article);
            version.setOffice(office);
            version.setNumber(1);
            version.setDocument(normalized.json());
            version.setPlainText(normalized.plainText());
            version.setHash("f".repeat(64));
            version.setReason(VersionReason.MANUAL);
            version.setCommittedBy(membership);
            version = dataManager.save(version);
        }

        article.setCurrentVersion(version);
        article = dataManager.save(article);

        checkRun = dataManager.create(CheckRun.class);
        checkRun.setArticle(article);
        checkRun.setOffice(office);
        checkRun.setTextVersion(version);
        checkRun.setCheckType(CheckType.STYLE);
        checkRun.setScope(RunScope.FULL);
        checkRun.setStatus(CheckRunStatus.QUEUED);
        checkRun.setReport(reportService.newQueuedReport(List.of(FAILED_BLOCK_ID)));
        checkRun = dataManager.save(checkRun);
    }

    @Test
    void articleListViewIsReadOnlyAndContainsSeededArticle() {
        viewNavigators.view(UiTestUtils.getCurrentView(), ArticleListView.class).navigate();
        ArticleListView listView = UiTestUtils.getCurrentView();
        assertThat(listView).isNotNull();

        DataGrid<Article> articlesDataGrid = UiTestUtils.getComponent(listView, "articlesDataGrid");
        assertThat(articlesDataGrid.getItems().getItems())
                .anyMatch(a -> seededTitle.equals(a.getTitle()));
        assertThat(articlesDataGrid.getAction("createAction")).isNull();
        assertThat(articlesDataGrid.getAction("editAction")).isNull();
        assertThat(articlesDataGrid.getAction("removeAction")).isNull();
        assertThat(articlesDataGrid.getAction("viewAction")).isNotNull();
    }

    @Test
    void articleDetailViewIsReadOnlyAndShowsChildGrids() {
        viewNavigators.detailView(UiTestUtils.getCurrentView(), Article.class)
                .editEntity(article)
                .withViewClass(ArticleDetailView.class)
                .navigate();

        ArticleDetailView detailView = UiTestUtils.getCurrentView();
        assertThat(detailView).isNotNull();

        TypedTextField<String> titleField = UiTestUtils.getComponent(detailView, "titleField");
        JmixComboBox<?> stateField = UiTestUtils.getComponent(detailView, "stateField");
        assertThat(titleField.isReadOnly()).isTrue();
        assertThat(stateField.isReadOnly()).isTrue();

        assertThatThrownBy(() -> UiTestUtils.getComponent(detailView, "saveAndCloseButton"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(detailView.isReadOnly()).isTrue();

        DataGrid<TextVersion> versionsDataGrid = UiTestUtils.getComponent(detailView, "versionsDataGrid");
        assertThat(versionsDataGrid.getItems().getItems()).anyMatch(tv -> Integer.valueOf(1).equals(tv.getNumber()));

        DataGrid<CheckRun> checkRunsDataGrid = UiTestUtils.getComponent(detailView, "checkRunsDataGrid");
        assertThat(checkRunsDataGrid.getItems().getItems()).isNotEmpty();
    }

    @AfterEach
    void cleanup() {
        if (office != null) {
            TestEventCleanup.deleteForOffices(dataManager, List.of(office));
        }
        if (article != null && article.getId() != null) {
            Article loaded = dataManager.load(Article.class).id(article.getId()).optional().orElse(null);
            if (loaded != null) {
                loaded.setCurrentVersion(null);
                dataManager.save(loaded);
            }
        }
        removeFresh(checkRun);
        removeFresh(version);
        removeFresh(article);
        removeFresh(membership);
        removeFresh(office);
        office = null;
        article = null;
        version = null;
        checkRun = null;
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
