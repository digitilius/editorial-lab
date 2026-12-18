// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { apiClient } from "../api/client";
import { unwrap } from "../api/problem";
import type { components } from "../api/schema";
import type { Finding, FindingsFilters, FindingsSource } from "./findingsSource";

export type { Finding, FindingsFilters };

export type CheckRun = components["schemas"]["CheckRun"];
export type CheckType = components["schemas"]["CheckType"];
export type RunScope = components["schemas"]["RunScope"];
export type CheckRunStatus = components["schemas"]["CheckRunStatus"];
export type Discussion = components["schemas"]["Discussion"];
export type FindingCreate = components["schemas"]["FindingCreate"];
export type FindingDecision = components["schemas"]["FindingDecision"];
export type RunRequest = components["schemas"]["RunRequest"];

export async function listFindings(
  articleId: string,
  filters?: FindingsFilters,
): Promise<Finding[]> {
  return unwrap(
    await apiClient.GET("/articles/{id}/findings", {
      params: { path: { id: articleId }, query: filters },
    }),
  );
}

export const apiFindingsSource: FindingsSource = { listFindings };

export async function createFinding(
  articleId: string,
  body: FindingCreate,
): Promise<Finding> {
  return unwrap(
    await apiClient.POST("/articles/{id}/findings", {
      params: { path: { id: articleId } },
      body,
    }),
  );
}

export async function decideFinding(findingId: string, body: FindingDecision): Promise<Finding> {
  return unwrap(
    await apiClient.POST("/findings/{id}/decision", {
      params: { path: { id: findingId } },
      body,
    }),
  );
}

type BatchDecisionBody = {
  findingIds: string[];
  decision: FindingDecision;
};

export async function decideFindingsBatch(body: BatchDecisionBody): Promise<Finding[]> {
  return unwrap(
    await apiClient.POST("/findings/decisions", {
      body,
    }),
  );
}

export async function listDiscussion(findingId: string): Promise<Discussion[]> {
  return unwrap(
    await apiClient.GET("/findings/{id}/discussion", {
      params: { path: { id: findingId } },
    }),
  );
}

export async function postDiscussion(
  findingId: string,
  body: { text: string; parent?: string },
): Promise<Discussion> {
  return unwrap(
    await apiClient.POST("/findings/{id}/discussion", {
      params: { path: { id: findingId } },
      body,
    }),
  );
}

export async function getPassport(articleId: string): Promise<CheckRun[]> {
  return unwrap(
    await apiClient.GET("/articles/{id}/runs", {
      params: { path: { id: articleId } },
    }),
  );
}

export async function startRuns(articleId: string, body: RunRequest): Promise<CheckRun[]> {
  return unwrap(
    await apiClient.POST("/articles/{id}/runs", {
      params: { path: { id: articleId } },
      body,
    }),
  );
}