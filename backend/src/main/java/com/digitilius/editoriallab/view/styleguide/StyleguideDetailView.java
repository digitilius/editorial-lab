// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.styleguide;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.upload.Upload;
import com.vaadin.flow.server.streams.UploadHandler;
import com.vaadin.flow.data.provider.Query;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.streams.DownloadHandler;
import com.vaadin.flow.server.streams.DownloadResponse;
import io.jmix.core.DataManager;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.component.textarea.JmixTextArea;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.view.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "styleguides/:id", layout = MainView.class)
@ViewController(id = "editlab_Styleguide.detail")
@ViewDescriptor(path = "styleguide-detail-view.xml")
@EditedEntityContainer("styleguideDc")
public class StyleguideDetailView extends StandardDetailView<Styleguide> {

    private static final int MAX_IMPORT_BYTES = 2 * 1024 * 1024;

    @Autowired
    private DataManager dataManager;
    @Autowired
    private Notifications notifications;

    @ViewComponent
    private MessageBundle messageBundle;
    @ViewComponent
    private JmixTextArea contentField;
    @ViewComponent
    private Anchor exportAnchor;
    @ViewComponent
    private HorizontalLayout importHBox;


    @Subscribe
    public void onInit(InitEvent event) {
        contentField.addClassName("font-family-mono");
        contentField.setWidthFull();
        contentField.setMinHeight("24em");
        setupImportUpload();
        setupExportAnchor();
    }

    @Subscribe
    public void onInitEntity(InitEntityEvent<Styleguide> event) {
        event.getEntity().setActive(true);
    }

    @Subscribe("exportButton")
    public void onExportButtonClick(ClickEvent<JmixButton> event) {
        exportAnchor.getElement().executeJs("this.click()");
    }

    @Install(to = "officeField", subject = "itemsFetchCallback")
    private Stream<EditorialOffice> officeFieldItemsFetchCallback(Query<EditorialOffice, String> query) {
        String filter = query.getFilter().orElse("");
        String search = "%" + filter + "%";
        List<EditorialOffice> items = dataManager.load(EditorialOffice.class)
                .query("""
                        select o from editlab_EditorialOffice o
                        where lower(o.name) like lower(:search)
                        order by o.name
                        """)
                .parameter("search", search)
                .firstResult(query.getOffset())
                .maxResults(query.getLimit())
                .list();
        EditorialOffice selected = getEditedEntity().getOffice();
        if (selected != null && items.stream().noneMatch(o -> o.getId().equals(selected.getId()))) {
            items = new ArrayList<>(items);
            items.addFirst(selected);
        }
        return items.stream();
    }

    private void setupImportUpload() {
        Upload upload = new Upload(UploadHandler.inMemory((metadata, data) -> {
            try {
                String text = StyleguideMarkdownIo.readUtf8(new ByteArrayInputStream(data));
                contentField.setValue(text);
                Styleguide entity = getEditedEntity();
                entity.setContent(text);
                if (entity.getName() == null || entity.getName().isBlank()) {
                    String baseName = StyleguideMarkdownIo.baseNameWithoutExtension(metadata.fileName());
                    if (!baseName.isBlank()) {
                        entity.setName(baseName);
                    }
                }
            } catch (Exception ex) {
                notifications.create(messageBundle.getMessage("import.failed"))
                        .withType(Notifications.Type.ERROR)
                        .show();
            }
        }));
        upload.setMaxFileSize(MAX_IMPORT_BYTES);
        upload.setAcceptedFileTypes(".md", ".markdown", ".txt");
        upload.setUploadButton(new Button(messageBundle.getMessage("import.action")));
        upload.addFileRejectedListener(event -> notifications.create(event.getErrorMessage())
                .withType(Notifications.Type.ERROR)
                .show());
        upload.setWidthFull();
        importHBox.add(upload);
    }

    private void setupExportAnchor() {
        exportAnchor.setVisible(false);
        exportAnchor.setHref(DownloadHandler.fromInputStream(downloadEvent -> {
            Styleguide entity = getEditedEntity();
            String fileName = StyleguideMarkdownIo.sanitizeExportFileName(entity.getName()) + ".md";
            String body = entity.getContent() == null ? "" : entity.getContent();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            downloadEvent.setFileName(fileName);
            downloadEvent.setContentType("text/markdown; charset=utf-8");
            downloadEvent.setContentLength(bytes.length);
            return new DownloadResponse(new ByteArrayInputStream(bytes), fileName, "text/markdown; charset=utf-8", bytes.length);
        }));
        exportAnchor.setText(messageBundle.getMessage("export.download"));
        exportAnchor.getElement().setAttribute("download", true);
    }
}