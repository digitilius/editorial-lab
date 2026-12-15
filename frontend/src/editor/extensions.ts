// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Document } from "@tiptap/extension-document";
import { Paragraph } from "@tiptap/extension-paragraph";
import { Heading } from "@tiptap/extension-heading";
import { BulletList } from "@tiptap/extension-bullet-list";
import { OrderedList } from "@tiptap/extension-ordered-list";
import { ListItem } from "@tiptap/extension-list-item";
import { Blockquote } from "@tiptap/extension-blockquote";
import { CodeBlock } from "@tiptap/extension-code-block";
import { HorizontalRule } from "@tiptap/extension-horizontal-rule";
import { HardBreak } from "@tiptap/extension-hard-break";
import { Text } from "@tiptap/extension-text";
import { Bold } from "@tiptap/extension-bold";
import { Italic } from "@tiptap/extension-italic";
import { Code } from "@tiptap/extension-code";
import { Link } from "@tiptap/extension-link";
import { Strike } from "@tiptap/extension-strike";
import { Subscript } from "@tiptap/extension-subscript";
import { Superscript } from "@tiptap/extension-superscript";
import type { Extensions } from "@tiptap/core";
import { UndoRedo } from "@tiptap/extensions";

import { SCHEMA_VERSION } from "./contract";
import { UniqueBlockId } from "./uniqueBlockId";

// Every block node carries attrs.blockId; it is kept in the JSON only, never rendered to HTML.
const blockIdAttribute = {
  blockId: {
    default: null,
    rendered: false,
  },
};

const DocumentWithVersion = Document.extend({
  addAttributes() {
    return {
      schemaVersion: {
        default: SCHEMA_VERSION,
        rendered: false,
      },
    };
  },
});

const ParagraphWithBlockId = Paragraph.extend({
  addAttributes() {
    return {
      ...this.parent?.(),
      ...blockIdAttribute,
    };
  },
});

const HeadingWithBlockId = Heading.configure({ levels: [1, 2, 3, 4] }).extend({
  addAttributes() {
    return {
      ...this.parent?.(),
      ...blockIdAttribute,
    };
  },
});

const BulletListWithBlockId = BulletList.extend({
  addAttributes() {
    return {
      ...this.parent?.(),
      ...blockIdAttribute,
    };
  },
});

const OrderedListWithBlockId = OrderedList.extend({
  addAttributes() {
    return {
      ...this.parent?.(),
      ...blockIdAttribute,
    };
  },
});

// List item and blockquote content follow api/document.schema.json (TipTap's default is "block+").
const ListItemWithBlockId = ListItem.extend({
  content: "paragraph (paragraph | bulletList | orderedList)*",
  addAttributes() {
    return {
      ...this.parent?.(),
      ...blockIdAttribute,
    };
  },
});

const BlockquoteWithBlockId = Blockquote.extend({
  content: "(paragraph | bulletList | orderedList)+",
  addAttributes() {
    return {
      ...this.parent?.(),
      ...blockIdAttribute,
    };
  },
});

// Code blocks hold plain text only: no inline nodes, no marks.
const CodeBlockWithBlockId = CodeBlock.extend({
  content: "text*",
  marks: "",
  addAttributes() {
    return {
      ...this.parent?.(),
      ...blockIdAttribute,
    };
  },
});

const HorizontalRuleWithBlockId = HorizontalRule.extend({
  addAttributes() {
    return {
      ...this.parent?.(),
      ...blockIdAttribute,
    };
  },
});

// TipTap's Code mark excludes "_" (all other marks); the contract allows any combination,
// so bold + code text would lose a mark on load without this override.
const CodeMark = Code.extend({
  excludes: "",
});

// No link-click navigation or autolinking inside the editor.
const LinkMark = Link.configure({
  openOnClick: false,
  autolink: false,
});

const baseTextExtensions: Extensions = [
  DocumentWithVersion,
  ParagraphWithBlockId,
  HeadingWithBlockId,
  BulletListWithBlockId,
  OrderedListWithBlockId,
  ListItemWithBlockId,
  BlockquoteWithBlockId,
  CodeBlockWithBlockId,
  HorizontalRuleWithBlockId,
  HardBreak,
  Text,
  Bold,
  Italic,
  CodeMark,
  LinkMark,
  Strike,
  Subscript,
  Superscript,
];

export interface TextEditorExtensionsOptions {
  uniqueBlockId?: boolean;
  undoRedo?: boolean;
}

/** TipTap extensions for the text part of the document contract (no figures, tables or footnotes yet). */
export function getTextEditorExtensions({
  uniqueBlockId = true,
  undoRedo = false,
}: TextEditorExtensionsOptions = {}): Extensions {
  const extensions = [...baseTextExtensions];
  if (uniqueBlockId) extensions.push(UniqueBlockId);
  if (undoRedo) extensions.push(UndoRedo);
  return extensions;
}
