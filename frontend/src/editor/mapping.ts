// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { getSchema, type JSONContent } from "@tiptap/core";

import { DocumentMappingError } from "./errors";
import { getTextEditorExtensions } from "./extensions";
import { validateDocumentJson } from "./validate";

const schema = getSchema(getTextEditorExtensions());

/**
 * Turns the backend document JSON into editor JSON. Refuses unknown or not yet supported nodes
 * and marks, other schema versions and anything the editor schema would change or drop.
 */
export function fromDocument(input: unknown): JSONContent {
  validateDocumentJson(input);
  try {
    const node = schema.nodeFromJSON(input);
    // check() rejects content the schema does not allow (e.g. a heading in a list item).
    node.check();
    return node.toJSON() as JSONContent;
  } catch (error) {
    if (error instanceof RangeError) {
      throw new DocumentMappingError("VALIDATION", error.message, [{ message: error.message, pointer: "" }]);
    }
    throw error;
  }
}
