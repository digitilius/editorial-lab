// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.dictionary;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.DictionaryEntryStatus;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.service.DictionaryEntryImportService;
import com.digitilius.editoriallab.service.DictionaryEntryImportService.ImportResult;
import com.digitilius.editoriallab.service.dictionary.DictionaryEntryOfficeSync;
import com.digitilius.editoriallab.view.dictionary.DictionarySpreadsheetIo.ParsedRow;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.upload.Upload;
import com.vaadin.flow.data.provider.Query;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.streams.DownloadHandler;
import com.vaadin.flow.server.streams.DownloadResponse;
import com.vaadin.flow.server.streams.UploadHandler;
import io.jmix.core.DataManager;
import io.jmix.core.EntityStates;
import io.jmix.core.FetchPlan;
import io.jmix.flowui.Notifications;
import io.jmix.flowui.component.combobox.JmixComboBox;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.model.CollectionLoader;
import io.jmix.flowui.view.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;

@Route(value = "dictionaries/:id", layout = MainView.class)
@ViewController(id = "editlab_Dictionary.detail")
@ViewDescriptor(path = "dictionary-detail-view.xml")
@EditedEntityContainer("dictionaryDc")
public class DictionaryDetailView extends StandardDetailView<Dictionary> {

    private static final int MAX_IMPORT_BYTES = 5 * 1024 * 1024;
    private static final List<DictionaryKind> NEW_DICTIONARY_KINDS =
            List.of(DictionaryKind.GLOSSARY, DictionaryKind.STOPWORDS);

    @Autowired
    private DataManager dataManager;
    @Autowired
    private EntityStates entityStates;
    @Autowired
    private Notifications notifications;
    @Autowired
    private DictionaryEntryImportService importService;

    @ViewComponent
    private MessageBundle messageBundle;
    @ViewComponent
    private JmixComboBox<DictionaryKind> kindField;
    @ViewComponent
    private HorizontalLayout importHBox;
    @ViewComponent
    private Anchor exportCsvAnchor;
    @ViewComponent
    private Anchor exportXlsxAnchor;
    @ViewComponent
    private CollectionLoader<DictionaryEntry> entriesDl;

    private EditorialOffice officeBeforeEdit;

    @Subscribe
    public void onInit(InitEvent event) {
        kindField.setItems(NEW_DICTIONARY_KINDS);
        setupImportUpload();
        setupExportAnchors();
    }

    @Subscribe
    public void onInitEntity(InitEntityEvent<Dictionary> event) {
        event.getEntity().setKind(DictionaryKind.GLOSSARY);
        event.getEntity().setIsDefault(false);
    }

    @Subscribe
    public void onBeforeShow(BeforeShowEvent event) {
        Dictionary dictionary = getEditedEntity();
        officeBeforeEdit = dictionary.getOffice();
        if (dictionary.getKind() == DictionaryKind.STYLEGUIDE) {
            // Legacy rows keep their type visible; new dictionaries only offer glossary/stopwords.
            kindField.setItems(DictionaryKind.STYLEGUIDE, DictionaryKind.GLOSSARY, DictionaryKind.STOPWORDS);
            kindField.setReadOnly(true);
            kindField.setHelperText(messageBundle.getMessage("field.kind.legacyStyleguide"));
        } else {
            kindField.setReadOnly(false);
            kindField.setHelperText(null);
        }
    }

    @Subscribe("exportCsvButton")
    public void onExportCsvButtonClick(ClickEvent<JmixButton> event) {
        exportCsvAnchor.getElement().executeJs("this.click()");
    }

    @Subscribe("exportXlsxButton")
    public void onExportXlsxButtonClick(ClickEvent<JmixButton> event) {
        exportXlsxAnchor.getElement().executeJs("this.click()");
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

    @Install(to = "entriesDataGrid.createAction", subject = "initializer")
    private void entriesDataGridCreateInitializer(DictionaryEntry entry) {
        ensureDictionaryPersisted();
        Dictionary dictionary = getEditedEntity();
        DictionaryEntryOfficeSync.syncOffice(entry, dictionary);
        entry.setStatus(DictionaryEntryStatus.APPROVED);
    }

    @Install(to = "entriesDataGrid.createAction", subject = "enabledRule")
    private boolean entriesCreateEnabledRule() {
        return canManageEntries();
    }

    @Install(to = "entriesDataGrid.editAction", subject = "enabledRule")
    private boolean entriesEditEnabledRule() {
        return canManageEntries();
    }

    @Subscribe
    public void onBeforeSave(BeforeSaveEvent event) {
        Dictionary dictionary = getEditedEntity();
        boolean officeChanged = !java.util.Objects.equals(officeBeforeEdit, dictionary.getOffice());
        for (DictionaryEntry entry : entriesDl.getContainer().getItems()) {
            DictionaryEntryOfficeSync.syncOffice(entry, dictionary);
        }
        if (officeChanged && dictionary.getId() != null) {
            propagateOfficeToAllEntries(dictionary);
        }
        officeBeforeEdit = dictionary.getOffice();
    }

    private void propagateOfficeToAllEntries(Dictionary dictionary) {
        List<DictionaryEntry> entries = dataManager.load(DictionaryEntry.class)
                .query("select e from editlab_DictionaryEntry e where e.dictionary.id = :dictionaryId")
                .parameter("dictionaryId", dictionary.getId())
                .list();
        for (DictionaryEntry entry : entries) {
            DictionaryEntryOfficeSync.syncOffice(entry, dictionary);
        }
        if (!entries.isEmpty()) {
            dataManager.save(entries.toArray());
        }
    }

    private boolean canManageEntries() {
        Dictionary dictionary = getEditedEntity();
        return dictionary.getName() != null && !dictionary.getName().isBlank();
    }

    private void setupImportUpload() {
        Upload upload = new Upload(UploadHandler.inMemory((metadata, data) -> {
            try {
                ensureDictionaryPersisted();
                ImportResult result = importService.importRows(
                        getEditedEntity(), new ByteArrayInputStream(data), metadata.fileName());
                entriesDl.load();
                notifications.create(messageBundle.formatMessage("import.summary",
                                result.inserted(), result.updated(), result.skipped()))
                        .show();
            } catch (IOException | RuntimeException ex) {
                notifications.create(messageBundle.getMessage("import.failed"))
                        .withType(Notifications.Type.ERROR)
                        .show();
            }
        }));
        upload.setMaxFileSize(MAX_IMPORT_BYTES);
        upload.setAcceptedFileTypes(".csv", ".xlsx");
        upload.setUploadButton(new Button(messageBundle.getMessage("import.action")));
        upload.addFileRejectedListener(event -> notifications.create(event.getErrorMessage())
                .withType(Notifications.Type.ERROR)
                .show());
        upload.setWidthFull();
        importHBox.add(upload);
    }

    private void ensureDictionaryPersisted() {
        Dictionary dictionary = getEditedEntity();
        if (dictionary.getName() == null || dictionary.getName().isBlank()) {
            throw new IllegalStateException("Dictionary name is required before import");
        }
        if (dictionary.getKind() == null) {
            dictionary.setKind(DictionaryKind.GLOSSARY);
        }
        if (entityStates.isNew(dictionary)) {
            getViewData().getDataContext().save();
        }
    }

    private void setupExportAnchors() {
        exportCsvAnchor.setVisible(false);
        exportCsvAnchor.setHref(DownloadHandler.fromInputStream(downloadEvent -> {
            byte[] bytes = exportBytes(false);
            String fileName = DictionarySpreadsheetIo.sanitizeExportFileName(getEditedEntity().getName()) + ".csv";
            downloadEvent.setFileName(fileName);
            downloadEvent.setContentType("text/csv; charset=utf-8");
            downloadEvent.setContentLength(bytes.length);
            return new DownloadResponse(
                    new ByteArrayInputStream(bytes), fileName, "text/csv; charset=utf-8", bytes.length);
        }));
        exportCsvAnchor.setText(messageBundle.getMessage("export.download"));
        exportCsvAnchor.getElement().setAttribute("download", true);

        exportXlsxAnchor.setVisible(false);
        exportXlsxAnchor.setHref(DownloadHandler.fromInputStream(downloadEvent -> {
            byte[] bytes = exportBytes(true);
            String fileName = DictionarySpreadsheetIo.sanitizeExportFileName(getEditedEntity().getName()) + ".xlsx";
            downloadEvent.setContentType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            downloadEvent.setFileName(fileName);
            downloadEvent.setContentLength(bytes.length);
            return new DownloadResponse(
                    new ByteArrayInputStream(bytes),
                    fileName,
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    bytes.length);
        }));
        exportXlsxAnchor.setText(messageBundle.getMessage("export.download"));
        exportXlsxAnchor.getElement().setAttribute("download", true);
    }

    private byte[] exportBytes(boolean xlsx) {
        Dictionary dictionary = getEditedEntity();
        List<DictionaryEntry> entries;
        if (dictionary.getId() != null) {
            entries = dataManager.load(DictionaryEntry.class)
                    .query("select e from editlab_DictionaryEntry e where e.dictionary.id = :dictionaryId "
                            + "order by e.term")
                    .parameter("dictionaryId", dictionary.getId())
                    .fetchPlan(FetchPlan.BASE)
                    .list();
        } else {
            entries = List.of();
        }
        List<ParsedRow> rows = entries.stream()
                .map(e -> DictionarySpreadsheetIo.fromEntry(
                        e.getTerm(),
                        e.getPreferred(),
                        e.getVariants(),
                        e.getRule(),
                        e.getComment(),
                        e.getSeverity() == null ? null : e.getSeverity().getId(),
                        e.getStatus()))
                .toList();
        try {
            return xlsx ? DictionarySpreadsheetIo.exportXlsx(rows) : DictionarySpreadsheetIo.exportCsv(rows);
        } catch (IOException ex) {
            throw new IllegalStateException("Export failed", ex);
        }
    }
}