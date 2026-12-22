// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { apiClient } from "../api/client";
import { ApiError, isConflict, unwrap } from "../api/problem";
import type { components } from "../api/schema";

export type Outline = components["schemas"]["Outline"];
export type OutlineItem = components["schemas"]["OutlineItem"];

export type OutlinePath = number[];

export function normalizeItems(items: OutlineItem[]): OutlineItem[] {
  return items.map((item) => ({
    ...item,
    children: normalizeItems(item.children ?? []),
  }));
}

export function cloneOutline(outline: Outline): Outline {
  return JSON.parse(JSON.stringify(outline)) as Outline;
}

export function stripClientOnlyFields(items: OutlineItem[]): OutlineItem[] {
  return items.map((item) => {
    const stripped: OutlineItem = {
      text: item.text.trim(),
      children: stripClientOnlyFields(normalizeItems(item.children ?? [])),
    };
    if (item.id) {
      stripped.id = item.id;
    }
    return stripped;
  });
}

function hasNonBlankDescendant(item: OutlineItem): boolean {
  if (item.text.trim()) {
    return true;
  }
  return normalizeItems(item.children ?? []).some(hasNonBlankDescendant);
}

/** Removes items with blank text and no non-blank descendants (before save). */
export function pruneBlankItems(items: OutlineItem[]): OutlineItem[] {
  return normalizeItems(items)
    .map((item) => ({
      ...item,
      children: pruneBlankItems(item.children ?? []),
    }))
    .filter((item) => item.text.trim() || hasNonBlankDescendant(item));
}

/** True when a blank item still has meaningful content in its subtree. */
export function hasBlankItemWithNonBlankDescendant(items: OutlineItem[]): boolean {
  for (const item of normalizeItems(items)) {
    const children = item.children ?? [];
    if (!item.text.trim() && children.some((child) => hasNonBlankDescendant(child))) {
      return true;
    }
    if (hasBlankItemWithNonBlankDescendant(children)) {
      return true;
    }
  }
  return false;
}

export const BLANK_OUTLINE_ITEM_MESSAGE = "Заполните текст пункта плана";

function cloneItems(items: OutlineItem[]): OutlineItem[] {
  return JSON.parse(JSON.stringify(items)) as OutlineItem[];
}

function resolvePath(items: OutlineItem[], path: OutlinePath): OutlineItem[] {
  let current = items;
  for (let depth = 0; depth < path.length - 1; depth += 1) {
    const index = path[depth]!;
    const item = current[index];
    if (!item) {
      return current;
    }
    if (!item.children) {
      item.children = [];
    }
    current = item.children;
  }
  return current;
}

export function setItemText(items: OutlineItem[], path: OutlinePath, text: string): OutlineItem[] {
  const next = cloneItems(normalizeItems(items));
  const parent = resolvePath(next, path);
  const index = path[path.length - 1]!;
  const item = parent[index];
  if (!item) {
    return next;
  }
  parent[index] = { ...item, text };
  return next;
}

export function addRootItem(items: OutlineItem[]): OutlineItem[] {
  const next = cloneItems(normalizeItems(items));
  next.push({ text: "", children: [] });
  return next;
}

export function addChildItem(items: OutlineItem[], parentPath: OutlinePath): OutlineItem[] {
  const next = cloneItems(normalizeItems(items));
  const parent = resolvePath(next, parentPath);
  const index = parentPath[parentPath.length - 1]!;
  const item = parent[index];
  if (!item) {
    return next;
  }
  const children = [...(item.children ?? []), { text: "", children: [] }];
  parent[index] = { ...item, children };
  return next;
}

export function deleteItem(items: OutlineItem[], path: OutlinePath): OutlineItem[] {
  const next = cloneItems(normalizeItems(items));
  const parent = resolvePath(next, path);
  const index = path[path.length - 1]!;
  parent.splice(index, 1);
  return next;
}

export function moveItemUp(items: OutlineItem[], path: OutlinePath): OutlineItem[] {
  const index = path[path.length - 1]!;
  if (index <= 0) {
    return items;
  }
  const next = cloneItems(normalizeItems(items));
  const parent = resolvePath(next, path);
  const [moved] = parent.splice(index, 1);
  if (!moved) {
    return items;
  }
  parent.splice(index - 1, 0, moved);
  return next;
}

export function moveItemDown(items: OutlineItem[], path: OutlinePath): OutlineItem[] {
  const next = cloneItems(normalizeItems(items));
  const parent = resolvePath(next, path);
  const index = path[path.length - 1]!;
  if (index >= parent.length - 1) {
    return items;
  }
  const [moved] = parent.splice(index, 1);
  if (!moved) {
    return items;
  }
  parent.splice(index + 1, 0, moved);
  return next;
}

export type WorkingOutline = {
  thesis: string;
  angle: string;
  items: OutlineItem[];
};

export function outlineToWorking(outline: Outline): WorkingOutline {
  return {
    thesis: outline.thesis ?? "",
    angle: outline.angle ?? "",
    items: normalizeItems(outline.items ?? []),
  };
}

export function workingSnapshotForCompare(working: WorkingOutline): WorkingOutline {
  return {
    thesis: working.thesis.trim(),
    angle: working.angle.trim(),
    items: normalizeItems(working.items),
  };
}

export function buildPutBody(
  baseRevision: number,
  working: WorkingOutline,
): { revision: number; thesis?: string; angle?: string; items: OutlineItem[] } {
  const pruned = pruneBlankItems(working.items);
  const items = stripClientOnlyFields(pruned);
  const thesis = working.thesis.trim() || undefined;
  const angle = working.angle.trim() || undefined;
  return { revision: baseRevision, thesis, angle, items };
}

export function outlineMutationErrorMessage(error: unknown): string {
  if (!(error instanceof ApiError)) {
    return "Нет связи с сервером";
  }
  const { status, problem } = error;
  if (status === 403) {
    return "Недостаточно прав";
  }
  if (status === 404) {
    return "Материал или план не найден";
  }
  const fallback = "Не удалось сохранить план";
  if (status === 400) {
    const detail = problem.detail?.trim();
    return detail ? `${fallback}: ${detail}` : fallback;
  }
  return error.message || fallback;
}

export function isStaleOutlineRevision(error: unknown): boolean {
  return isConflict(error);
}

export async function getOutline(articleId: string): Promise<Outline> {
  return unwrap(
    await apiClient.GET("/articles/{id}/outline", {
      params: { path: { id: articleId } },
    }),
  );
}

export async function putOutline(articleId: string, body: Outline): Promise<Outline> {
  return unwrap(
    await apiClient.PUT("/articles/{id}/outline", {
      params: { path: { id: articleId } },
      body,
    }),
  );
}