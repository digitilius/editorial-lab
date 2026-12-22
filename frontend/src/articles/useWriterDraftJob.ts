// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useCallback, useEffect, useRef, useState } from "react";

import { apiClient } from "../api/client";
import { unwrap } from "../api/problem";
import { queryKeys } from "../api/queryKeys";
import type { components } from "../api/schema";
import {
  isWriterDraftAlreadyInProgress,
  startWriterDraft,
  writerDraftErrorMessage,
} from "./writerDraftApi";

export type WriterDraftJobPhase = "idle" | "posting" | "waiting" | "timedOut";

export interface WriterDraftJobTiming {
  pollIntervalMs?: number;
  timeoutMs?: number;
}

const DEFAULT_POLL_MS = 4000;
const DEFAULT_TIMEOUT_MS = 180_000;

function draftQueryKey(articleId: string) {
  return ["draft", articleId] as const;
}

function versionsQueryKey(articleId: string) {
  return ["versions", articleId] as const;
}

function panelQueryKey(articleId: string) {
  return ["article", articleId, "panel"] as const;
}

async function fetchArticle(articleId: string): Promise<components["schemas"]["Article"]> {
  return unwrap(
    await apiClient.GET("/articles/{id}", {
      params: { path: { id: articleId } },
    }),
  );
}

export function useWriterDraftJob(articleId: string, timing: WriterDraftJobTiming = {}) {
  const pollIntervalMs = timing.pollIntervalMs ?? DEFAULT_POLL_MS;
  const timeoutMs = timing.timeoutMs ?? DEFAULT_TIMEOUT_MS;
  const queryClient = useQueryClient();

  const [phase, setPhase] = useState<WriterDraftJobPhase>("idle");
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [resumeNotice, setResumeNotice] = useState<string | null>(null);
  const startedAtRef = useRef<number | null>(null);

  const articleQuery = useQuery({
    queryKey: queryKeys.article(articleId),
    queryFn: () => fetchArticle(articleId),
    enabled: phase === "waiting",
  });

  const invalidatePollTargets = useCallback(() => {
    void queryClient.invalidateQueries({ queryKey: queryKeys.article(articleId) });
    void queryClient.invalidateQueries({ queryKey: draftQueryKey(articleId) });
  }, [articleId, queryClient]);

  const finishSuccess = useCallback(() => {
    startedAtRef.current = null;
    void queryClient.invalidateQueries({ queryKey: draftQueryKey(articleId) });
    void queryClient.invalidateQueries({ queryKey: versionsQueryKey(articleId) });
    void queryClient.invalidateQueries({ queryKey: panelQueryKey(articleId) });
    void queryClient.invalidateQueries({ queryKey: queryKeys.article(articleId) });
    setResumeNotice(null);
    setPhase("idle");
  }, [articleId, queryClient]);

  const start = useCallback(async () => {
    setErrorMessage(null);
    setResumeNotice(null);
    setPhase("posting");
    try {
      await startWriterDraft(articleId);
      startedAtRef.current = Date.now();
      setPhase("waiting");
    } catch (error: unknown) {
      if (isWriterDraftAlreadyInProgress(error)) {
        startedAtRef.current = Date.now();
        setResumeNotice("Черновик уже пишется");
        setPhase("waiting");
        return;
      }
      setErrorMessage(writerDraftErrorMessage(error));
      setPhase("idle");
    }
  }, [articleId]);

  useEffect(() => {
    if (phase !== "waiting") {
      return;
    }
    const timer = window.setInterval(() => {
      invalidatePollTargets();
    }, pollIntervalMs);
    return () => window.clearInterval(timer);
  }, [phase, pollIntervalMs, invalidatePollTargets]);

  useEffect(() => {
    if (phase !== "waiting" || startedAtRef.current === null) {
      return;
    }
    const checkTimeout = () => {
      const startedAt = startedAtRef.current;
      if (startedAt === null) {
        return;
      }
      if (Date.now() - startedAt >= timeoutMs) {
        startedAtRef.current = null;
        setPhase("timedOut");
        setResumeNotice(null);
      }
    };
    checkTimeout();
    const timer = window.setInterval(checkTimeout, Math.min(pollIntervalMs, 1000));
    return () => window.clearInterval(timer);
  }, [phase, timeoutMs, pollIntervalMs]);

  useEffect(() => {
    if (phase !== "waiting") {
      return;
    }
    const state = articleQuery.data?.state;
    if (!state || state === "assignment") {
      return;
    }
    let cancelled = false;
    queueMicrotask(() => {
      if (!cancelled) {
        finishSuccess();
      }
    });
    return () => {
      cancelled = true;
    };
  }, [phase, articleQuery.data?.state, finishSuccess]);

  const waiting = phase === "waiting";
  const busy = phase === "posting" || waiting;

  return {
    phase,
    waiting,
    busy,
    errorMessage,
    resumeNotice,
    timedOut: phase === "timedOut",
    start,
  };
}