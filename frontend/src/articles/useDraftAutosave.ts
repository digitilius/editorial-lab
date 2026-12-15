// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useCallback, useEffect, useRef, useState } from "react";

import { apiClient } from "../api/client";
import { ApiError, unwrap } from "../api/problem";
import type { components } from "../api/schema";

export type Draft = components["schemas"]["Draft"];
type DocumentJson = components["schemas"]["DraftPut"]["doc"];
type Timer = ReturnType<typeof setTimeout>;

export async function getDraft(articleId: string): Promise<Draft> {
  const result = await apiClient.GET("/articles/{id}/draft", {
    params: { path: { id: articleId } },
  });
  // Response inference widens recursive schema tuples; retain the contract type at this boundary.
  return (await unwrap(result)) as Draft;
}

async function putDraft(articleId: string, revision: number, doc: DocumentJson): Promise<Draft> {
  const result = await apiClient.PUT("/articles/{id}/draft", {
    params: { path: { id: articleId } },
    body: { revision, doc },
  });
  return (await unwrap(result)) as Draft;
}

export const DRAFT_AUTOSAVE_DEBOUNCE_MS = 3000;

export interface DraftSaveState {
  status: "idle" | "pending" | "saving" | "saved" | "error" | "conflict";
  savedAt?: Date;
  message?: string;
}

const messageOf = (error: unknown) =>
  error instanceof Error ? error.message : "Не удалось сохранить черновик";
const isStale = (error: unknown) =>
  error instanceof ApiError && error.status === 409 && error.problem.code === "STALE_REVISION";
const cancelTimer = (r: { timer: Timer | null }) => {
  if (r.timer !== null) clearTimeout(r.timer);
  r.timer = null;
};
const schedule = (r: { timer: Timer | null }, callback: () => void) => {
  cancelTimer(r);
  r.timer = setTimeout(callback, DRAFT_AUTOSAVE_DEBOUNCE_MS);
};
const savedState = (draft: Draft): DraftSaveState => ({
  status: "saved",
  savedAt: draft.savedAt ? new Date(draft.savedAt) : new Date(),
});

export function useDraftAutosave({
  articleId,
  initialDraft,
  editable,
}: {
  articleId: string;
  initialDraft: Draft;
  editable: boolean;
}) {
  const [editorDraft, setEditorDraft] = useState(initialDraft);
  const [editorSession, setEditorSession] = useState(0);
  const [state, setState] = useState<DraftSaveState>({ status: "idle" });
  const local = useRef({
    doc: initialDraft.doc,
    revision: initialDraft.revision,
    generation: 0,
    savedGeneration: 0,
    timer: null as Timer | null,
    inFlight: false,
    savePromise: null as Promise<void> | null,
    conflict: false,
    disposed: false,
    editable,
  });

  const save = useCallback(
    async function save(flushing = false): Promise<void> {
      const r = local.current;
      cancelTimer(r);
      if (
        (r.disposed && !flushing) ||
        !r.editable ||
        r.conflict ||
        r.inFlight ||
        r.generation === r.savedGeneration
      ) {
        return;
      }
      const generation = r.generation;
      r.inFlight = true;
      if (!flushing && !r.disposed) setState({ status: "saving" });
      const run: Promise<void> = (async () => {
        try {
          const saved = await putDraft(articleId, r.revision, r.doc);
          r.revision = saved.revision;
          r.savedGeneration = generation;
          if (r.disposed) return;
          const trailing = r.generation !== generation;
          setState(trailing ? { status: r.editable ? "pending" : "idle" } : savedState(saved));
          if (trailing && r.editable) schedule(r, () => void save());
        } catch (error) {
          cancelTimer(r);
          if (r.disposed) return;
          r.conflict = isStale(error);
          setState({ status: r.conflict ? "conflict" : "error", message: messageOf(error) });
        } finally {
          r.inFlight = false;
          // Only one save runs at a time (inFlight), so this promise is the current one.
          r.savePromise = null;
        }
      })();
      r.savePromise = run;
      await run;
    },
    [articleId],
  );

  const onChange = useCallback(
    (doc: DocumentJson) => {
      const r = local.current;
      r.doc = doc;
      r.generation += 1;
      if (r.disposed || !r.editable || r.conflict) return;
      setState({ status: "pending" });
      schedule(r, () => void save());
    },
    [save],
  );

  const onMappingError = useCallback((error: Error) => {
    const r = local.current;
    cancelTimer(r);
    if (!r.disposed) {
      setState({ status: r.conflict ? "conflict" : "error", message: error.message });
    }
  }, []);

  const retry = useCallback(() => {
    cancelTimer(local.current);
    void save();
  }, [save]);

  const flush = useCallback(async (): Promise<boolean> => {
    const r = local.current;
    cancelTimer(r);
    if (!r.editable) return !r.conflict && r.generation === r.savedGeneration;
    if (r.conflict) return false;
    while (r.generation !== r.savedGeneration) {
      if (r.inFlight) {
        await r.savePromise;
        if (r.conflict) return false;
        continue;
      }
      const before = r.savedGeneration;
      await save(true);
      if (r.conflict) return false;
      if (r.savedGeneration === before && r.generation !== r.savedGeneration) return false;
      cancelTimer(r);
    }
    if (r.inFlight) await r.savePromise;
    return !r.conflict && r.generation === r.savedGeneration;
  }, [save]);

  const recover = useCallback(
    async (overwrite: boolean) => {
      const r = local.current;
      if (r.disposed || r.inFlight || !r.editable) return;
      const confirmed =
        overwrite || window.confirm("Загрузить серверную версию? Локальный текст будет заменён.");
      if (!confirmed) return;
      cancelTimer(r);
      r.inFlight = true;
      setState({ status: "saving" });
      try {
        const latest = await getDraft(articleId);
        if (r.disposed || !r.editable) return;
        r.revision = latest.revision;
        if (!overwrite) {
          r.doc = latest.doc;
          r.generation = r.savedGeneration = 0;
          r.conflict = false;
          setEditorDraft(latest);
          setEditorSession((session) => session + 1);
          setState({ status: "idle" });
          return;
        }
        const generation = r.generation;
        const saved = await putDraft(articleId, latest.revision, r.doc);
        r.revision = saved.revision;
        r.savedGeneration = generation;
        r.conflict = false;
        if (r.disposed) return;
        const trailing = r.generation !== generation;
        setState(trailing ? { status: r.editable ? "pending" : "idle" } : savedState(saved));
        if (trailing && r.editable) schedule(r, () => void save());
      } catch (error) {
        r.conflict = true;
        if (!r.disposed) setState({ status: "conflict", message: messageOf(error) });
      } finally {
        r.inFlight = false;
      }
    },
    [articleId, save],
  );
  const reloadServer = useCallback(() => recover(false), [recover]);
  const overwriteLocal = useCallback(() => recover(true), [recover]);

  useEffect(() => {
    const r = local.current;
    r.editable = editable;
    if (!editable) {
      cancelTimer(r);
      if (!r.inFlight && !r.conflict) setState({ status: "idle" });
    }
  }, [editable]);

  useEffect(() => {
    const r = local.current;
    r.disposed = false;
    return () => {
      r.disposed = true;
      cancelTimer(r);
      if (r.editable && !r.conflict && !r.inFlight && r.generation !== r.savedGeneration) {
        void save(true);
      }
    };
  }, [save]);

  return {
    editorDraft,
    editorSession,
    state,
    onChange,
    onMappingError,
    retry,
    reloadServer,
    overwriteLocal,
    flush,
  };
}
