// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

export {
  BLOCK_ID_PATTERN,
  CONTRACT_MARK_TYPES,
  CONTRACT_NODE_TYPES,
  generateBlockId,
  IMPLEMENTED_NODE_TYPES,
  LINK_HREF_PATTERN,
  SCHEMA_VERSION,
  UNSUPPORTED_NODE_TYPES,
} from "./contract.ts";
export { DocumentMappingError } from "./errors.ts";
export type { DocumentMappingErrorCode, DocumentValidationDetail } from "./errors.ts";
export { getTextEditorExtensions } from "./extensions.ts";
export type { TextEditorExtensionOptions } from "./extensions.ts";
export { fromDocument, toDocument } from "./mapping.ts";
export type { DocumentJson } from "./mapping.ts";
export { UniqueBlockId, uniqueBlockIdPreventMeta } from "./uniqueBlockId.ts";
export { validateDocumentStructure } from "./validate.ts";