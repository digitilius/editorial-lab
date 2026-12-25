// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "./schema";

export type ArticleState = components["schemas"]["ArticleState"];
export type WorkActionType = components["schemas"]["WorkActionType"];

export const ARTICLE_STATES: ArticleState[] = [
  "assignment",
  "draft",
  "review",
  "meaningClosed",
  "readyToRelease",
  "published",
  "rejected",
];

export const ACTION_TYPES: WorkActionType[] = [
  "self_check",
  "write",
  "review",
  "close_meaning",
  "release",
  "digest_select",
  "proofread",
  "glossary_review",
];

export const articleStateLabel: Record<ArticleState, string> = {
  assignment: "Задание",
  draft: "Черновик",
  review: "На приёмке",
  meaningClosed: "Смысл закрыт",
  readyToRelease: "Готов к выпуску",
  published: "Опубликован",
  rejected: "Отклонён",
};

export const actionTypeLabel: Record<WorkActionType, string> = {
  self_check: "Черновик и самопроверка",
  write: "Задание агенту",
  review: "Приёмка и разбор смысла",
  close_meaning: "Закрытие смысла",
  release: "Выпуск",
  digest_select: "Отбор для дайджеста",
  proofread: "Вычитка перевода",
  glossary_review: "Согласование термина",
};

export const articleStateColor: Record<ArticleState, string> = {
  assignment: "gray",
  draft: "blue",
  review: "yellow",
  meaningClosed: "violet",
  readyToRelease: "teal",
  published: "green",
  rejected: "red",
};
