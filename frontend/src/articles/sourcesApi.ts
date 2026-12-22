// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { apiClient } from "../api/client";
import { ApiError, unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { MAX_DOCX_BYTES, splitServerErrors } from "./createArticle";

export type SourceDocument = components["schemas"]["SourceDocument"];
export type SourceDocumentCreate = components["schemas"]["SourceDocumentCreate"];
export type SourceDocumentKind = components["schemas"]["SourceDocumentKind"];

export const MAX_SOURCE_FILE_BYTES = MAX_DOCX_BYTES;
export const SOURCE_FILE_ACCEPT = ".txt,.md,.markdown,.docx";

export type SourceFormKind = "note" | "transcript" | "url" | "file";

const SOURCE_FILE_EXTENSIONS = [".txt", ".md", ".markdown", ".docx"];

const SOURCE_KNOWN_FIELDS = new Set(["title", "url", "text", "file"]);

function trimOrUndefined(value: string | undefined): string | undefined {
  const trimmed = value?.trim();
  return trimmed ? trimmed : undefined;
}

function isSourceFile(file: File): boolean {
  const name = file.name.toLowerCase();
  return SOURCE_FILE_EXTENSIONS.some((ext) => name.endsWith(ext));
}

export function validateSourceForm(
  kind: SourceFormKind,
  fields: { text?: string; url?: string; file?: File | null },
): Record<string, string> {
  const errors: Record<string, string> = {};
  if (kind === "note" || kind === "transcript") {
    if (!fields.text?.trim()) {
      errors.text = "Введите текст";
    }
  } else if (kind === "url") {
    if (!fields.url?.trim()) {
      errors.url = "Введите ссылку";
    }
  } else if (!fields.file) {
    errors.file = "Выберите файл";
  } else if (!isSourceFile(fields.file)) {
    errors.file = "Нужен файл .txt, .md или .docx";
  } else if (fields.file.size > MAX_SOURCE_FILE_BYTES) {
    errors.file = "Файл больше 20 МБ";
  }
  return errors;
}

export function sourceFieldErrors(error: unknown): Record<string, string> {
  return splitServerErrors(error, SOURCE_KNOWN_FIELDS).fields;
}

export function sourceServerErrors(error: unknown): {
  fields: Record<string, string>;
  other: string[];
} {
  return splitServerErrors(error, SOURCE_KNOWN_FIELDS);
}

export function sourceMutationErrorMessage(
  operation: "add" | "delete",
  error: unknown,
): string {
  if (!(error instanceof ApiError)) {
    return "Нет связи с сервером";
  }
  const { status, problem } = error;
  if (status === 403) {
    return "Недостаточно прав";
  }
  if (status === 404) {
    return "Источник или материал не найден";
  }
  if (status === 413) {
    return "Файл больше 20 МБ";
  }
  const fallback =
    operation === "add" ? "Не удалось добавить источник" : "Не удалось удалить источник";
  if (status === 400) {
    const detail = problem.detail?.trim();
    return detail ? `${fallback}: ${detail}` : fallback;
  }
  return error.message || fallback;
}

export async function listSources(articleId: string): Promise<SourceDocument[]> {
  return unwrap(
    await apiClient.GET("/articles/{id}/sources", {
      params: { path: { id: articleId } },
    }),
  );
}

export async function addSourceJson(
  articleId: string,
  body: SourceDocumentCreate,
): Promise<SourceDocument> {
  return unwrap(
    await apiClient.POST("/articles/{id}/sources", {
      params: { path: { id: articleId } },
      body,
    }),
  );
}

export async function addSourceFile(
  articleId: string,
  file: File,
  title?: string,
): Promise<SourceDocument> {
  const trimmedTitle = trimOrUndefined(title);
  return unwrap(
    await apiClient.POST("/articles/{id}/sources", {
      params: { path: { id: articleId } },
      body: {
        file: file as unknown as string,
        ...(trimmedTitle ? { title: trimmedTitle } : {}),
      },
      bodySerializer: (body) => {
        const form = new FormData();
        form.set("file", file);
        if (body.title) {
          form.set("title", body.title);
        }
        return form;
      },
    }),
  );
}

export async function deleteSource(sourceId: string): Promise<void> {
  await unwrap(
    await apiClient.DELETE("/sources/{id}", {
      params: { path: { id: sourceId } },
    }),
  );
}