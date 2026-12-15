// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

export type DocumentMappingErrorCode =
  | "SCHEMA_VERSION"
  | "UNKNOWN_NODE"
  | "UNSUPPORTED_NODE"
  | "VALIDATION";

export type DocumentValidationDetail = {
  message: string;
  pointer: string;
};

export class DocumentMappingError extends Error {
  readonly code: DocumentMappingErrorCode;
  readonly details: DocumentValidationDetail[];

  constructor(
    code: DocumentMappingErrorCode,
    message: string,
    details: DocumentValidationDetail[],
  ) {
    super(message);
    this.name = "DocumentMappingError";
    this.code = code;
    this.details = details;
  }
}