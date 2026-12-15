// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Extension, type JSONContent } from "@tiptap/core";
import { MarkdownManager } from "@tiptap/markdown";
import { Fragment, Slice, type Node as ProseMirrorNode, type Schema } from "@tiptap/pm/model";
import { Plugin, PluginKey } from "@tiptap/pm/state";

import { LINK_HREF_PATTERN, MEDIA_ID_PATTERN } from "./contract";

const BLOCK_MARKDOWN = /^ {0,3}(?:#{1,6} |[-*+] |\d+[.)] |> |```)/m;
const INLINE_MARKDOWN = /\*\*[^*\n]+\*\*|\[[^\]\n]+\]\((?:https?:\/\/|mailto:)[^)]+\)/;
const TABLE_SEPARATOR = /^\s*\|?\s*:?-{3,}:?\s*(?:\|\s*:?-{3,}:?\s*)+\|?\s*$/;

/** Recognizes deliberate markdown without treating ordinary punctuation as markup. */
export function looksLikeMarkdown(text: string): boolean {
  if (BLOCK_MARKDOWN.test(text) || INLINE_MARKDOWN.test(text)) return true;
  const lines = text.split(/\r\n?|\n/);
  return lines.length > 1 && lines[0]!.includes("|") && TABLE_SEPARATOR.test(lines[1]!);
}

function contractMarks(node: ProseMirrorNode) {
  return node.marks.filter(
    (mark) =>
      mark.type.name !== "link" ||
      (typeof mark.attrs.href === "string" && LINK_HREF_PATTERN.test(mark.attrs.href)),
  );
}

function sanitizeNode(node: ProseMirrorNode, schema: Schema): ProseMirrorNode | null {
  if (node.isText) return node.mark(contractMarks(node));
  if (node.type === schema.nodes.image) {
    const mediaId = node.attrs.mediaId;
    return typeof mediaId === "string" && MEDIA_ID_PATTERN.test(mediaId) ? node : null;
  }

  const content = sanitizePastedFragment(node.content, schema);
  if (node.type === schema.nodes.figure && content.firstChild?.type !== schema.nodes.image) {
    const caption = content.content.find((child) => child.type === schema.nodes.figcaption);
    if (!caption || caption.content.size === 0) return null;
    return schema.nodes.paragraph!.create({ blockId: null }, caption.content, contractMarks(node));
  }

  const attrs = node.type.spec.attrs?.blockId ? { ...node.attrs, blockId: null } : node.attrs;
  return node.type.create(attrs, content, contractMarks(node));
}

/** Removes copied ids and clipboard content that cannot be represented by the contract. */
export function sanitizePastedFragment(fragment: Fragment, schema: Schema): Fragment {
  const content = fragment.content
    .map((node) => sanitizeNode(node, schema))
    .filter((node): node is ProseMirrorNode => node !== null);
  return Fragment.fromArray(content);
}

function normalizeMarkdownNode(node: JSONContent, schema: Schema): JSONContent | null {
  const type = node.type;
  if (!type || type === "image" || !schema.nodes[type] || (type === "text" && !node.text)) {
    return null;
  }
  const content = node.content
    ?.map((child) => normalizeMarkdownNode(child, schema))
    .filter((child): child is JSONContent => child !== null);
  const marks = node.marks?.filter((mark) => mark.type && schema.marks[mark.type]);
  const level = node.attrs?.level;
  const attrs =
    type === "heading" && typeof level === "number" && level > 4
      ? { ...node.attrs, level: 4 }
      : node.attrs;
  return { ...node, attrs, content, marks };
}

/** Markdown fallbacks (e.g. an image's alt text) may leave inline nodes at the top level. */
function wrapTopLevelInline(content: JSONContent[], schema: Schema): JSONContent[] {
  const blocks: JSONContent[] = [];
  let inline: JSONContent[] = [];
  const flush = () => {
    if (inline.length > 0) blocks.push({ type: "paragraph", content: inline });
    inline = [];
  };
  for (const node of content) {
    if (schema.nodes[node.type!]?.isInline) inline.push(node);
    else {
      flush();
      blocks.push(node);
    }
  }
  flush();
  return blocks;
}

export const ContractPaste = Extension.create({
  name: "contractPaste",

  addProseMirrorPlugins() {
    const markdown = new MarkdownManager({
      extensions: this.editor.extensionManager.extensions,
    });
    return [
      new Plugin({
        key: new PluginKey("contractPaste"),
        props: {
          transformPasted: (slice, view) =>
            new Slice(
              sanitizePastedFragment(slice.content, view.state.schema),
              slice.openStart,
              slice.openEnd,
            ),
          handlePaste: (view, event) => {
            const data = event.clipboardData;
            if (!data || data.getData("text/html")) return false;
            // Inside a code block, markdown is literal text: keep the default paste.
            if (view.state.selection.$from.parent.type.spec.code) return false;
            const text = data.getData("text/plain");
            if (!text || !looksLikeMarkdown(text)) return false;

            let slice: Slice;
            try {
              const schema = view.state.schema;
              const parsed = markdown.parse(text);
              const content = parsed.content
                ?.map((node) => normalizeMarkdownNode(node, schema))
                .filter((node): node is JSONContent => node !== null);
              const doc = schema.nodeFromJSON({
                type: "doc",
                content: wrapTopLevelInline(content ?? [], schema),
              });
              const fragment = sanitizePastedFragment(doc.content, schema);
              // Fall back to the default paste rather than insert content outside the schema.
              schema.topNodeType.create(null, fragment).check();
              slice = Slice.maxOpen(fragment);
            } catch {
              return false;
            }
            const tr = view.state.tr.replaceSelection(slice);
            view.dispatch(tr.scrollIntoView().setMeta("paste", true).setMeta("uiEvent", "paste"));
            return true;
          },
        },
      }),
    ];
  },
});
