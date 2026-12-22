// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { apiClient } from "../api/client";
import { ApiError, unwrap, type Problem } from "../api/problem";
import type { components } from "../api/schema";

export type Article = components["schemas"]["Article"];
export type Import = components["schemas"]["Import"];
export type TextFormat = NonNullable<components["schemas"]["ArticleCreate"]["textFormat"]>;

export const DOCX_ACCEPT =
  ".docx,application/vnd.openxmlformats-officedocument.wordprocessingml.document";
export const MAX_DOCX_BYTES = 20 * 1024 * 1024;

const POLL_INTERVAL_MS = 1000;
const POLL_TIMEOUT_MS = 60_000;

export class ImportFailedError extends Error {
  readonly warnings: string[];

  constructor(warnings: string[]) {
    super("Import failed");
    this.name = "ImportFailedError";
    this.warnings = warnings;
  }
}

export class ImportTimeoutError extends Error {
  constructor() {
    super("Import timed out");
    this.name = "ImportTimeoutError";
  }
}

function trimOrUndefined(value: string | undefined): string | undefined {
  const trimmed = value?.trim();
  return trimmed ? trimmed : undefined;
}

export async function createFromPaste(input: {
  office: string;
  title: string;
  text: string;
  textFormat: TextFormat;
  requirementsText?: string;
  deadline?: string;
}): Promise<Article> {
  return unwrap(
    await apiClient.POST("/articles", {
      body: {
        office: input.office,
        title: input.title.trim(),
        source: "paste",
        text: input.text,
        textFormat: input.textFormat,
        requirementsText: trimOrUndefined(input.requirementsText),
        deadline: trimOrUndefined(input.deadline),
      },
    }),
  );
}

function sleep(ms: number, signal?: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) {
      reject(signal.reason instanceof Error ? signal.reason : new DOMException("Aborted", "AbortError"));
      return;
    }
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      clearTimeout(timer);
      reject(signal?.reason instanceof Error ? signal.reason : new DOMException("Aborted", "AbortError"));
    };
    signal?.addEventListener("abort", onAbort, { once: true });
  });
}

export async function uploadDocx(
  office: string,
  file: File,
  options?: { pollIntervalMs?: number; timeoutMs?: number; signal?: AbortSignal },
): Promise<Import> {
  const pollIntervalMs = options?.pollIntervalMs ?? POLL_INTERVAL_MS;
  const timeoutMs = options?.timeoutMs ?? POLL_TIMEOUT_MS;

  const created = await unwrap(
    await apiClient.POST("/imports", {
      // The generated schema models multipart `file` as string; the runtime expects a File.
      // Cast only at this boundary so the rest of the code stays typed.
      body: { file: file as unknown as string, office },
      bodySerializer: (body) => {
        const form = new FormData();
        form.set("file", file);
        form.set("office", body.office);
        return form;
      },
      signal: options?.signal,
    }),
  );

  const deadline = Date.now() + timeoutMs;
  let current: Import = created;
  while (current.status === "pending") {
    if (Date.now() >= deadline) {
      throw new ImportTimeoutError();
    }
    await sleep(pollIntervalMs, options?.signal);
    current = await unwrap(
      await apiClient.GET("/imports/{id}", {
        params: { path: { id: current.id } },
        signal: options?.signal,
      }),
    );
  }
  if (current.status === "failed") {
    throw new ImportFailedError(current.warnings ?? []);
  }
  return current;
}

export async function createFromImport(input: {
  office: string;
  title: string;
  importId: string;
  requirementsText?: string;
  deadline?: string;
}): Promise<Article> {
  return unwrap(
    await apiClient.POST("/articles", {
      body: {
        office: input.office,
        title: input.title.trim(),
        source: "upload",
        importId: input.importId,
        textFormat: "plain",
        requirementsText: trimOrUndefined(input.requirementsText),
        deadline: trimOrUndefined(input.deadline),
      },
    }),
  );
}

export async function createFromWriter(input: {
  office: string;
  title: string;
  requirementsText?: string;
  deadline?: string;
}): Promise<Article> {
  return unwrap(
    await apiClient.POST("/articles", {
      body: {
        office: input.office,
        title: input.title.trim(),
        source: "writer",
        textFormat: "plain",
        requirementsText: trimOrUndefined(input.requirementsText),
        deadline: trimOrUndefined(input.deadline),
      },
    }),
  );
}

const KNOWN_FIELDS = new Set(["title", "office", "text", "requirementsText", "deadline", "file"]);

function pointerField(pointer: string | undefined): string | null {
  if (!pointer) {
    return null;
  }
  // Supports JSON Pointer (/title, #/title) and plain field names (title).
  const trimmed = pointer.replace(/^#?\//, "");
  const segment = trimmed.split("/").pop() ?? trimmed;
  if (segment === "importId") {
    return "file";
  }
  return KNOWN_FIELDS.has(segment) ? segment : null;
}

/** Splits server-side validation errors into visible field errors and remaining messages. */
export function splitServerErrors(
  error: unknown,
  visibleFields: ReadonlySet<string>,
): { fields: Record<string, string>; other: string[] } {
  if (!(error instanceof ApiError)) {
    return { fields: {}, other: [] };
  }
  const problem: Problem = error.problem;
  const errors = problem.errors ?? [];
  const fields: Record<string, string> = {};
  const other: string[] = [];
  for (const item of errors) {
    const message = item.message;
    if (!message) {
      continue;
    }
    const field = pointerField(item.pointer);
    if (field && visibleFields.has(field)) {
      if (!fields[field]) {
        fields[field] = message;
      }
    } else if (!other.includes(message)) {
      other.push(message);
    }
  }
  return { fields, other };
}

/**
 * Maps server-side validation errors to form field names. Unknown pointers are ignored so the
 * caller can show them as a general error.
 */
export function fieldErrors(error: unknown): Record<string, string> {
  return splitServerErrors(error, KNOWN_FIELDS).fields;
}
