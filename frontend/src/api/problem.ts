// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { components } from "./schema";

/** RFC 9457 problem body; every field is optional because the server may omit them. */
export type Problem = Partial<components["schemas"]["Problem"]>;

export interface ApiResult<T> {
  data?: T;
  error?: unknown;
  response: Response;
}

export class ApiError extends Error {
  readonly status: number;
  readonly problem: Problem;

  constructor(status: number, problem: Problem) {
    super(problem.detail ?? problem.title ?? `HTTP ${status}`);
    this.name = "ApiError";
    this.status = status;
    this.problem = problem;
  }
}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === "object" && value !== null;

async function readProblemBody(response: Response): Promise<unknown> {
  try {
    return await response.json();
  } catch {
    return undefined;
  }
}

/** Builds an ApiError, falling back to the status text when the body is not a problem document. */
export function toApiError(response: Response, body: unknown): ApiError {
  const status = response.status;
  const problem: Problem = isRecord(body)
    ? (body as Problem)
    : { title: response.statusText || `HTTP ${status}`, status };
  return new ApiError(status, problem);
}

/** Returns the response data or throws ApiError with the parsed problem document. */
export async function unwrap<T>(result: ApiResult<T>): Promise<T> {
  if (result.response.ok) {
    return result.data as T;
  }
  const body = isRecord(result.error)
    ? result.error
    : await readProblemBody(result.response);
  throw toApiError(result.response, body);
}

export function isConflict(error: unknown): boolean {
  return error instanceof ApiError && error.status === 409;
}
