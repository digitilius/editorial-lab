// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useCallback, useEffect, useRef, useState } from "react";

import { apiClient } from "../api/client";
import { unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { digestErrorMessage, shouldRefetchDigestOnError } from "./digestErrorMessage";

type Digest = components["schemas"]["Digest"];
type DigestItem = components["schemas"]["DigestItem"];
type TranslationMode = components["schemas"]["TranslationMode"];

export type ItemEditState = {
  selected: boolean;
  translationMode?: TranslationMode;
  assistantNote: string;
};

export type DigestSaveState = {
  status: "idle" | "pending" | "saving" | "saved" | "error";
  message?: string;
};

export const DIGEST_AUTOSAVE_DEBOUNCE_MS = 2000;

type Timer = ReturnType<typeof setTimeout>;
type Baseline = Map<string, ItemEditState>;

function itemToEditState(item: DigestItem): ItemEditState {
  return {
    selected: item.selected === true,
    translationMode: item.translationMode,
    assistantNote: item.assistantNote ?? "",
  };
}

function baselineFromDigest(digest: Digest): Baseline {
  const map = new Map<string, ItemEditState>();
  for (const item of digest.items) {
    map.set(item.id, itemToEditState(item));
  }
  return map;
}

function workingFromDigest(digest: Digest): Map<string, ItemEditState> {
  return baselineFromDigest(digest);
}

function recomputeDirty(baseline: Baseline, working: Map<string, ItemEditState>): Set<string> {
  const dirty = new Set<string>();
  for (const [id, current] of working) {
    const base = baseline.get(id);
    if (!base) continue;
    if (
      current.selected !== base.selected ||
      current.translationMode !== base.translationMode ||
      current.assistantNote !== base.assistantNote
    ) {
      dirty.add(id);
    }
  }
  return dirty;
}

function buildPatchPayload(
  baseline: Baseline,
  working: Map<string, ItemEditState>,
  dirtyIds: Set<string>,
): components["schemas"]["DigestItemsPatch"]["items"] {
  const items: components["schemas"]["DigestItemsPatch"]["items"] = [];
  for (const id of dirtyIds) {
    const current = working.get(id);
    const base = baseline.get(id);
    if (!current || !base) continue;
    const patch: (typeof items)[number] = { id };
    let hasChange = false;
    if (current.selected !== base.selected) {
      patch.selected = current.selected;
      hasChange = true;
    }
    if (current.translationMode !== base.translationMode) {
      if (current.translationMode !== undefined) {
        patch.translationMode = current.translationMode;
        hasChange = true;
      }
    }
    if (current.assistantNote !== base.assistantNote) {
      patch.assistantNote = current.assistantNote.length === 0 ? null : current.assistantNote;
      hasChange = true;
    }
    if (hasChange) items.push(patch);
  }
  return items;
}

export function useDigestItemEdits({
  officeId,
  digestId,
  digest,
  enabled,
  onServerDigest,
  onConflict,
}: {
  officeId: string;
  digestId: string;
  digest: Digest | undefined;
  enabled: boolean;
  onServerDigest: (digest: Digest) => void;
  onConflict?: () => void;
}) {
  const [workingItems, setWorkingItems] = useState<Map<string, ItemEditState>>(new Map());
  const [dirtyCount, setDirtyCount] = useState(0);
  const [saveState, setSaveState] = useState<DigestSaveState>({ status: "idle" });
  const [selectedCount, setSelectedCount] = useState(0);
  const [saving, setSaving] = useState(false);
  const [, setRevision] = useState(0);

  const local = useRef({
    baseline: new Map<string, ItemEditState>(),
    working: new Map<string, ItemEditState>(),
    dirty: new Set<string>(),
    generation: 0,
    savedGeneration: 0,
    timer: null as Timer | null,
    inFlight: false,
    savePromise: null as Promise<boolean> | null,
    lastFailed: false,
    enabled,
    disposed: false,
    officeId,
    digestId,
  });

  const bumpUi = useCallback(() => {
    setRevision((v) => v + 1);
    setWorkingItems(new Map(local.current.working));
    setDirtyCount(local.current.dirty.size);
    let selected = 0;
    for (const edit of local.current.working.values()) {
      if (edit.selected) selected += 1;
    }
    setSelectedCount(selected);
  }, []);

  const cancelTimer = () => {
    if (local.current.timer !== null) clearTimeout(local.current.timer);
    local.current.timer = null;
  };

  const applyDigest = useCallback(
    (next: Digest, resetLocal: boolean) => {
      local.current.baseline = baselineFromDigest(next);
      if (resetLocal) {
        local.current.working = workingFromDigest(next);
        local.current.dirty = new Set();
        local.current.savedGeneration = local.current.generation;
      }
      bumpUi();
    },
    [bumpUi],
  );

  useEffect(() => {
    if (!digest) return;
    if (local.current.dirty.size > 0) return;
    applyDigest(digest, true);
  }, [digest, applyDigest]);

  useEffect(() => {
    local.current.enabled = enabled;
    local.current.officeId = officeId;
    local.current.digestId = digestId;
    if (!enabled) cancelTimer();
  }, [enabled, officeId, digestId]);

  const saveRef = useRef<(flushing?: boolean) => Promise<boolean>>(async () => true);

  useEffect(() => {
    const snapshot = local.current;
    snapshot.disposed = false;
    return () => {
      snapshot.disposed = true;
      if (snapshot.timer !== null) clearTimeout(snapshot.timer);
      snapshot.timer = null;
    };
  }, []);

  const save = useCallback(
    async (flushing = false): Promise<boolean> => {
      const r = local.current;
      cancelTimer();
      if (!r.enabled || r.disposed) return true;
      if (r.dirty.size === 0) return true;
      if (r.inFlight) {
        await r.savePromise;
        return !r.lastFailed;
      }

      const items = buildPatchPayload(r.baseline, r.working, r.dirty);
      if (items.length === 0) {
        r.dirty = new Set();
        bumpUi();
        return true;
      }

      const generation = r.generation;
      r.inFlight = true;
      setSaving(true);
      if (!flushing && !r.disposed) setSaveState({ status: "saving" });

      const run = (async (): Promise<boolean> => {
        try {
          const updated = await unwrap(
            await apiClient.PATCH("/offices/{id}/digests/{digestId}/items", {
              params: { path: { id: r.officeId, digestId: r.digestId } },
              body: { items },
            }),
          );
          r.lastFailed = false;
          onServerDigest(updated);
          r.baseline = baselineFromDigest(updated);
          const trailing = r.generation !== generation;
          if (!trailing) {
            for (const item of updated.items) {
              r.working.set(item.id, itemToEditState(item));
            }
            r.dirty = new Set();
            r.savedGeneration = generation;
            if (!r.disposed) setSaveState({ status: "saved" });
            bumpUi();
            return true;
          }
          for (const item of updated.items) {
            if (!r.dirty.has(item.id)) {
              r.working.set(item.id, itemToEditState(item));
            }
          }
          r.dirty = recomputeDirty(r.baseline, r.working);
          if (!r.disposed) setSaveState({ status: "pending" });
          bumpUi();
          r.timer = setTimeout(() => void saveRef.current(), DIGEST_AUTOSAVE_DEBOUNCE_MS);
          // Saved, but newer edits arrived meanwhile; flush() will save them.
          return true;
        } catch (error) {
          r.lastFailed = true;
          if (!r.disposed) {
            setSaveState({ status: "error", message: digestErrorMessage(error, "patch") });
          }
          if (shouldRefetchDigestOnError(error)) {
            onConflict?.();
          }
          return false;
        } finally {
          r.inFlight = false;
          r.savePromise = null;
          setSaving(false);
        }
      })();

      r.savePromise = run;
      return run;
    },
    [bumpUi, onConflict, onServerDigest],
  );

  useEffect(() => {
    saveRef.current = save;
  }, [save]);

  const touch = useCallback(
    (mutate: (working: Map<string, ItemEditState>) => void) => {
      const r = local.current;
      if (!r.enabled) return;
      mutate(r.working);
      r.generation += 1;
      r.dirty = recomputeDirty(r.baseline, r.working);
      bumpUi();
      if (r.dirty.size === 0) return;
      setSaveState({ status: "pending" });
      cancelTimer();
      r.timer = setTimeout(() => void saveRef.current(), DIGEST_AUTOSAVE_DEBOUNCE_MS);
    },
    [bumpUi],
  );

  const setItemSelected = useCallback(
    (itemId: string, selected: boolean) => {
      touch((working) => {
        const current = working.get(itemId);
        if (!current) return;
        const updated: ItemEditState = { ...current, selected };
        if (selected && !current.translationMode) {
          updated.translationMode = "full";
        }
        working.set(itemId, updated);
      });
    },
    [touch],
  );

  const setItemMode = useCallback(
    (itemId: string, mode: TranslationMode) => {
      touch((working) => {
        const current = working.get(itemId);
        if (!current) return;
        working.set(itemId, { ...current, translationMode: mode });
      });
    },
    [touch],
  );

  const setItemNote = useCallback(
    (itemId: string, note: string) => {
      touch((working) => {
        const current = working.get(itemId);
        if (!current) return;
        working.set(itemId, { ...current, assistantNote: note });
      });
    },
    [touch],
  );

  const saveManual = useCallback(() => {
    cancelTimer();
    void save(true);
  }, [save]);

  const flush = useCallback(async (): Promise<boolean> => {
    const r = local.current;
    cancelTimer();
    if (!r.enabled) return true;

    for (let attempt = 0; attempt < 8; attempt++) {
      if (r.inFlight) {
        await r.savePromise;
        if (r.lastFailed) return false;
        continue;
      }
      if (r.dirty.size === 0) return true;
      const ok = await save(true);
      if (!ok) return false;
    }

    return r.dirty.size === 0;
  }, [save]);

  return {
    workingItems,
    saveState,
    selectedCount,
    saving,
    setItemSelected,
    setItemMode,
    setItemNote,
    saveManual,
    flush,
    hasDirty: dirtyCount > 0,
  };
}