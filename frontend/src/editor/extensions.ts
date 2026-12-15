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
import { UndoRedo } from "@tiptap/extensions";
import type { Extensions } from "@tiptap/core";

import { SCHEMA_VERSION } from "./contract.ts";
import { UniqueBlockId } from "./uniqueBlockId.ts";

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

const CodeMark = Code.extend({
  excludes: "",
});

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

export type TextEditorExtensionOptions = {
  uniqueBlockId?: boolean;
  undoRedo?: boolean;
};

export function getTextEditorExtensions(
  options: TextEditorExtensionOptions = {},
): Extensions {
  const { uniqueBlockId = true, undoRedo = false } = options;
  const extensions: Extensions = [...baseTextExtensions];
  if (uniqueBlockId) {
    extensions.push(UniqueBlockId);
  }
  if (undoRedo) {
    extensions.push(UndoRedo);
  }
  return extensions;
}