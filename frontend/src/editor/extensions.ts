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
import { Table, TableCell, TableHeader, TableRow } from "@tiptap/extension-table";
import { HardBreak } from "@tiptap/extension-hard-break";
import { Text } from "@tiptap/extension-text";
import { Bold } from "@tiptap/extension-bold";
import { Italic } from "@tiptap/extension-italic";
import { Code } from "@tiptap/extension-code";
import { Link } from "@tiptap/extension-link";
import { Strike } from "@tiptap/extension-strike";
import { Subscript } from "@tiptap/extension-subscript";
import { Superscript } from "@tiptap/extension-superscript";
import { Node, type Attributes, type Extensions } from "@tiptap/core";
import { UndoRedo } from "@tiptap/extensions";

import { LINK_HREF_PATTERN, SCHEMA_VERSION } from "./contract";
import { ContractPaste } from "./paste";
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

const Figure = Node.create({
  name: "figure",
  group: "block",
  content: "image figcaption?",
  isolating: true,
  defining: true,
  addAttributes() {
    return { ...blockIdAttribute };
  },
  parseHTML() {
    return [{ tag: "figure" }];
  },
  renderHTML({ HTMLAttributes: attrs }) {
    return ["figure", attrs, 0];
  },
});

// Images reference media by id only; the editor never stores a display URL.
export const MediaImage = Node.create({
  name: "image",
  atom: true,
  selectable: true,
  draggable: false,
  addAttributes() {
    return {
      mediaId: {
        default: null,
        parseHTML: (element) => element.getAttribute("data-media-id"),
      },
      alt: { default: null },
    };
  },
  parseHTML() {
    return [{ tag: "img[data-media-id]" }];
  },
  renderHTML({ node }) {
    return ["img", { "data-media-id": node.attrs.mediaId, alt: node.attrs.alt }];
  },
});

const Figcaption = Node.create({
  name: "figcaption",
  content: "inline*",
  addAttributes() {
    return { ...blockIdAttribute };
  },
  parseHTML() {
    return [{ tag: "figcaption" }];
  },
  renderHTML({ HTMLAttributes: attrs }) {
    return ["figcaption", attrs, 0];
  },
});

const TableWithBlockId = Table.configure({ resizable: false }).extend({
  content: "tableRow+",
  addAttributes() {
    return { ...blockIdAttribute };
  },
});

const TableRowWithBlockId = TableRow.extend({
  content: "(tableCell | tableHeader)+",
  addAttributes() {
    return { ...blockIdAttribute };
  },
});

// Keep the stock HTML parsers for spans and widths, but exclude the 3.35.1 align attribute.
const TableCellWithBlockId = TableCell.extend({
  content: "paragraph+",
  addAttributes() {
    const parentAttributes: Attributes = this.parent?.() ?? {};
    return {
      colspan: parentAttributes.colspan,
      rowspan: parentAttributes.rowspan,
      colwidth: parentAttributes.colwidth,
      ...blockIdAttribute,
    };
  },
});

const TableHeaderWithBlockId = TableHeader.extend({
  content: "paragraph+",
  addAttributes() {
    const parentAttributes: Attributes = this.parent?.() ?? {};
    return {
      colspan: parentAttributes.colspan,
      rowspan: parentAttributes.rowspan,
      colwidth: parentAttributes.colwidth,
      ...blockIdAttribute,
    };
  },
});

const Footnotes = Node.create({
  name: "footnotes",
  group: "block",
  content: "paragraph+",
  addAttributes() {
    return { ...blockIdAttribute };
  },
  parseHTML() {
    return [{ tag: 'section[data-type="footnotes"]' }];
  },
  renderHTML() {
    return ["section", { "data-type": "footnotes" }, 0];
  },
});

// TipTap's Code mark excludes "_" (all other marks); the contract allows any combination,
// so bold + code text would lose a mark on load without this override.
const CodeMark = Code.extend({
  excludes: "",
});

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const SCHEME_PATTERN = /^[a-z][a-z0-9+.-]*:/i;

/**
 * Automatic links must end up with a contract href. Values with a scheme are kept only if the
 * scheme is http, https or mailto; a bare email becomes mailto:, a bare domain becomes http://.
 */
function hasContractAutoLinkHref(value: string): boolean {
  if (SCHEME_PATTERN.test(value)) return LINK_HREF_PATTERN.test(value);
  if (value.includes("@")) return EMAIL_PATTERN.test(value);
  return true;
}

// Keep clicks inert, and restrict typed and pasted automatic links to hrefs allowed by
// the contract.
const LinkMark = Link.configure({
  openOnClick: false,
  autolink: true,
  linkOnPaste: true,
  shouldAutoLink: hasContractAutoLinkHref,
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
  Figure,
  MediaImage,
  Figcaption,
  TableWithBlockId,
  TableRowWithBlockId,
  TableCellWithBlockId,
  TableHeaderWithBlockId,
  HorizontalRuleWithBlockId,
  Footnotes,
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

/** TipTap extensions for the implemented document contract. */
export function getTextEditorExtensions({
  uniqueBlockId = true,
  undoRedo = false,
}: TextEditorExtensionsOptions = {}): Extensions {
  const extensions = [...baseTextExtensions, ContractPaste];
  if (uniqueBlockId) extensions.push(UniqueBlockId);
  if (undoRedo) extensions.push(UndoRedo);
  return extensions;
}
