// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication;

import com.digitilius.editoriallab.api.generated.model.ArticlePublication;
import com.digitilius.editoriallab.api.generated.model.ReleaseGateChecklist;
import com.digitilius.editoriallab.api.generated.model.ReleaseGateChecklistItem;
import com.digitilius.editoriallab.api.generated.model.ReleaseGateChecklistItemId;
import com.digitilius.editoriallab.api.generated.model.ReleaseGateChecklistItemStatus;
import com.digitilius.editoriallab.entity.Article;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

@Component("editlab_ReleaseGateChecklistBuilder")
public class ReleaseGateChecklistBuilder {

  /** Staleness threshold for informational note on the original date row (mockup П.6). */
  public static final int STALE_THRESHOLD_MONTHS = 36;

  public ReleaseGateChecklist build(Article article, ArticlePublication publication, int mandatoryOpenFindings) {
    List<ReleaseGateChecklistItem> items = new ArrayList<>();
    items.add(attributionRow(publication));
    items.add(originalDateRow(article, publication));
    items.add(editorNoteRow(publication));
    items.add(aiDisclosureRow(publication));
    items.add(categoriesRow(publication));
    items.add(tagsRow(publication));
    items.add(mandatoryFindingsRow(mandatoryOpenFindings));

    int passed = 0;
    int blocking = 0;
    for (ReleaseGateChecklistItem item : items) {
      if (item.getStatus() == ReleaseGateChecklistItemStatus.PASSED) {
        passed++;
      } else if (item.getStatus() == ReleaseGateChecklistItemStatus.BLOCKING) {
        blocking++;
      }
    }
    ReleaseGateChecklist checklist = new ReleaseGateChecklist();
    checklist.setItems(items);
    checklist.setPassedCount(passed);
    checklist.setBlockingCount(blocking);
    return checklist;
  }

  private static ReleaseGateChecklistItem attributionRow(ArticlePublication publication) {
    boolean passed = !ArticlePublicationMapper.isBlank(publication.getAttribution());
    return row(
        ReleaseGateChecklistItemId.ATTRIBUTION,
        "Атрибуция: Оригинал / Автор / Перевод и редактура",
        passed,
        passed ? "Заполнена" : "Не заполнена",
        passed ? publication.getAttribution() : null);
  }

  private static ReleaseGateChecklistItem originalDateRow(Article article, ArticlePublication publication) {
    OffsetDateTime date = ArticlePublicationMapper.effectiveOriginalPublishedAt(article, publication);
    if (date == null) {
      return row(
          ReleaseGateChecklistItemId.ORIGINAL_DATE,
          "Дата оригинала и пометка об актуальности",
          false,
          "Дата оригинала не указана",
          null);
    }
    long ageMonths = ChronoUnit.MONTHS.between(date, OffsetDateTime.now());
    String freshnessNote =
        ageMonths > STALE_THRESHOLD_MONTHS
            ? "материал устарел"
            : "пометка «материал устарел» не требуется";
    String summary =
        formatRussianDate(date) + " · " + ageMonths + " мес. · " + freshnessNote;
    return row(
        ReleaseGateChecklistItemId.ORIGINAL_DATE,
        "Дата оригинала и пометка об актуальности",
        true,
        summary,
        null);
  }

  private static ReleaseGateChecklistItem editorNoteRow(ArticlePublication publication) {
    boolean passed = !ArticlePublicationMapper.isBlank(publication.getEditorNote());
    return row(
        ReleaseGateChecklistItemId.EDITOR_NOTE,
        "Врезка «От редактора»",
        passed,
        passed ? "Заполнена" : "Не заполнена",
        passed ? publication.getEditorNote() : null);
  }

  private static ReleaseGateChecklistItem aiDisclosureRow(ArticlePublication publication) {
    boolean passed = Boolean.TRUE.equals(publication.getAiDisclosure());
    return row(
        ReleaseGateChecklistItemId.AI_DISCLOSURE,
        "Декларация об использовании ИИ",
        passed,
        passed ? "Декларация включена" : "Декларация не включена",
        null);
  }

  private static ReleaseGateChecklistItem categoriesRow(ArticlePublication publication) {
    int count = publication.getCategories() == null ? 0 : publication.getCategories().size();
    boolean passed = count >= 3;
    return row(
        ReleaseGateChecklistItemId.CATEGORIES,
        "Рубрики: жанр, источник, полнота",
        passed,
        passed ? count + " рубрик" : count + " из 3 рубрик",
        null);
  }

  private static ReleaseGateChecklistItem tagsRow(ArticlePublication publication) {
    int count = publication.getTags() == null ? 0 : publication.getTags().size();
    boolean passed = count >= 2;
    return row(
        ReleaseGateChecklistItemId.TAGS,
        "Метки",
        passed,
        passed ? count + " меток" : count + " из 2 меток",
        null);
  }

  private static ReleaseGateChecklistItem mandatoryFindingsRow(int count) {
    boolean passed = count == 0;
    return row(
        ReleaseGateChecklistItemId.MANDATORY_FINDINGS,
        "Открытые обязательные находки: " + count,
        passed,
        passed ? "Нет открытых обязательных находок" : "Блокирует выпуск: нужен разбор или обход с причиной",
        null);
  }

  private static ReleaseGateChecklistItem row(
      ReleaseGateChecklistItemId id,
      String title,
      boolean passed,
      String summary,
      @Nullable String detail) {
    ReleaseGateChecklistItem item = new ReleaseGateChecklistItem();
    item.setId(id);
    item.setTitle(title);
    item.setStatus(passed ? ReleaseGateChecklistItemStatus.PASSED : ReleaseGateChecklistItemStatus.BLOCKING);
    item.setSummary(summary);
    item.setDetail(detail == null ? JsonNullable.of(null) : JsonNullable.of(detail));
    return item;
  }

  private static String formatRussianDate(OffsetDateTime date) {
    return date.toLocalDate().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));
  }
}