// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useCallback } from "react";
import { useSearchParams } from "react-router-dom";

import { ARTICLE_STATES, type ArticleState } from "../api/labels";

const ARTICLE_STATE_SET = new Set<string>(ARTICLE_STATES);

function asState(value: string | null): ArticleState | "" {
  if (value && ARTICLE_STATE_SET.has(value)) {
    return value as ArticleState;
  }
  return "";
}

function asPage(value: string | null): number {
  if (!value) return 0;
  const n = Number(value);
  return Number.isInteger(n) && n >= 0 ? n : 0;
}

const SUBJECT_TYPES = new Set(["ARTICLE", "DIGEST", "GLOSSARY_ENTRY"]);

export type WorkSubjectTypeFilter = "ARTICLE" | "DIGEST" | "GLOSSARY_ENTRY" | "";

function asSubjectType(value: string | null): WorkSubjectTypeFilter {
  if (value && SUBJECT_TYPES.has(value)) {
    return value as WorkSubjectTypeFilter;
  }
  return "";
}

export interface ActionFilters {
  office: string;
  subjectType: WorkSubjectTypeFilter;
  state: ArticleState | "";
  deadlineBefore: string;
}

function readActionFilters(params: URLSearchParams): ActionFilters {
  return {
    office: params.get("office") ?? "",
    subjectType: asSubjectType(params.get("subjectType")),
    state: asState(params.get("state")),
    deadlineBefore: params.get("deadlineBefore") ?? "",
  };
}

export function useActionFilters() {
  const [params, setParams] = useSearchParams();
  const filters = readActionFilters(params);

  const setFilter = useCallback(
    (patch: Partial<ActionFilters>) => {
      const next = new URLSearchParams(params);
      const merged = { ...readActionFilters(params), ...patch };
      for (const [key, value] of Object.entries(merged)) {
        if (value) next.set(key, value);
        else next.delete(key);
      }
      setParams(next);
    },
    [params, setParams],
  );

  return { filters, setFilter };
}

export interface ArticleFilters {
  office: string;
  state: ArticleState | "";
  q: string;
  page: number;
}

function readArticleFilters(params: URLSearchParams): ArticleFilters {
  return {
    office: params.get("office") ?? "",
    state: asState(params.get("state")),
    q: params.get("q") ?? "",
    page: asPage(params.get("page")),
  };
}

export function useArticleFilters() {
  const [params, setParams] = useSearchParams();
  const filters = readArticleFilters(params);

  const setFilter = useCallback(
    (patch: Partial<ArticleFilters>, options?: { keepPage?: boolean }) => {
      const next = new URLSearchParams(params);
      const merged = { ...readArticleFilters(params), ...patch };
      const resetsPage =
        !options?.keepPage && ("office" in patch || "state" in patch || "q" in patch);
      if (resetsPage) merged.page = 0;
      for (const [key, value] of Object.entries(merged)) {
        if (key === "page") {
          if (value && Number(value) > 0) next.set(key, String(value));
          else next.delete(key);
        } else if (value) {
          next.set(key, String(value));
        } else {
          next.delete(key);
        }
      }
      setParams(next);
    },
    [params, setParams],
  );

  return { filters, setFilter };
}
