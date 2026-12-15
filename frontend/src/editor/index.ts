// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

export { BLOCK_ID_PATTERN, generateBlockId, SCHEMA_VERSION } from "./contract";
export { DocumentMappingError } from "./errors";
export type { DocumentMappingErrorCode, DocumentValidationDetail } from "./errors";
export { getTextEditorExtensions } from "./extensions";
export type { TextEditorExtensionsOptions } from "./extensions";
export { fromDocument, toDocument } from "./mapping";
export type { DocumentJson } from "./mapping";
export { UniqueBlockId, uniqueBlockIdPreventMeta } from "./uniqueBlockId";
