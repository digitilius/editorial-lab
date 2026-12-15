// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";
import { getSchema, type JSONContent } from "@tiptap/core";
import { getTextEditorExtensions } from "./extensions";
import {
  BLOCK_ID_PATTERN,
  CONTRACT_MARK_TYPES,
  CONTRACT_NODE_TYPES,
  generateBlockId,
  IMPLEMENTED_NODE_TYPES,
  UNSUPPORTED_NODE_TYPES,
  WITHOUT_BLOCK_ID,
} from "./contract";

const schema = getSchema(getTextEditorExtensions());

const p = (id: string, text?: string) => ({
  type: "paragraph",
  attrs: { blockId: id },
  content: text ? [{ type: "text", text }] : undefined,
});

describe("editor schema contract", () => {
  it("has node and mark names matching the contract lists", () => {
    expect(Object.keys(schema.nodes).sort()).toEqual(
      [...IMPLEMENTED_NODE_TYPES].sort(),
    );
    expect(Object.keys(schema.marks).sort()).toEqual(
      [...CONTRACT_MARK_TYPES].sort(),
    );
    expect([...IMPLEMENTED_NODE_TYPES].sort()).toEqual([...CONTRACT_NODE_TYPES].sort());
    expect(UNSUPPORTED_NODE_TYPES.size).toBe(0);
  });

  it("gives every block node a blockId attribute with default null, but not image", () => {
    for (const [name, nodeType] of Object.entries(schema.nodes)) {
      if (WITHOUT_BLOCK_ID.has(name)) {
        expect(nodeType.spec.attrs?.blockId).toBeUndefined();
      } else {
        expect(nodeType.spec.attrs?.blockId).toBeDefined();
        expect(nodeType.spec.attrs?.blockId?.default).toBeNull();
      }
    }
  });

  it("defines doc.schemaVersion with default 1", () => {
    expect(schema.nodes.doc?.spec.attrs?.schemaVersion?.default).toBe(1);
  });

  it("defines table content, roles, and exact contract attributes", () => {
    expect(schema.nodes.table?.spec).toMatchObject({
      content: "tableRow+",
      tableRole: "table",
    });
    expect(schema.nodes.tableRow?.spec).toMatchObject({
      content: "(tableCell | tableHeader)+",
      tableRole: "row",
    });
    expect(schema.nodes.tableCell?.spec).toMatchObject({
      content: "paragraph+",
      tableRole: "cell",
    });
    expect(schema.nodes.tableHeader?.spec).toMatchObject({
      content: "paragraph+",
      tableRole: "header_cell",
    });

    for (const name of ["table", "tableRow"] as const) {
      expect(Object.keys(schema.nodes[name]?.spec.attrs ?? {})).toEqual(["blockId"]);
    }
    for (const name of ["tableCell", "tableHeader"] as const) {
      const attrs = schema.nodes[name]?.spec.attrs ?? {};
      expect(Object.keys(attrs).sort()).toEqual(["blockId", "colspan", "colwidth", "rowspan"]);
      expect(attrs.blockId?.default).toBeNull();
      expect(attrs.colspan).toMatchObject({ default: 1 });
      expect(attrs.rowspan).toMatchObject({ default: 1 });
      expect(attrs.colwidth).toMatchObject({ default: null });
    }
  });

  it("requires one initial image and at most one following figcaption in a figure", () => {
    const image: JSONContent = {
      type: "image",
      attrs: { mediaId: "6f1c0000-0000-4000-8000-000000000001" },
    };
    const caption: JSONContent = {
      type: "figcaption",
      attrs: { blockId: "b_figure0002" },
    };
    const figure = (content: JSONContent[]): JSONContent => ({
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        { type: "figure", attrs: { blockId: "b_figure0001" }, content },
      ],
    });

    expect(() => schema.nodeFromJSON(figure([image, image])).check()).toThrow();
    expect(() => schema.nodeFromJSON(figure([caption])).check()).toThrow();
    expect(() => schema.nodeFromJSON(figure([image, caption])).check()).not.toThrow();
  });

  it("rejects a listItem with a heading child", () => {
    const json = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "bulletList",
          attrs: { blockId: "b_aaaaaaaaa1" },
          content: [
            {
              type: "listItem",
              attrs: { blockId: "b_aaaaaaaaa2" },
              content: [
                {
                  type: "heading",
                  attrs: { blockId: "b_aaaaaaaaa3", level: 2 },
                  content: [{ type: "text", text: "bad" }],
                },
              ],
            },
          ],
        },
      ],
    };

    expect(() => schema.nodeFromJSON(json).check()).toThrow();
  });

  it("accepts a listItem whose children are paragraph then bulletList", () => {
    const json = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "bulletList",
          attrs: { blockId: "b_aaaaaaaaa1" },
          content: [
            {
              type: "listItem",
              attrs: { blockId: "b_aaaaaaaaa2" },
              content: [
                p("b_aaaaaaaaa3", "item"),
                {
                  type: "bulletList",
                  attrs: { blockId: "b_aaaaaaaaa4" },
                  content: [
                    {
                      type: "listItem",
                      attrs: { blockId: "b_aaaaaaaaa5" },
                      content: [p("b_aaaaaaaaa6", "nested")],
                    },
                  ],
                },
              ],
            },
          ],
        },
      ],
    };

    expect(() => schema.nodeFromJSON(json).check()).not.toThrow();
  });

  it("rejects a blockquote containing a heading but accepts paragraph and orderedList", () => {
    const bad = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "blockquote",
          attrs: { blockId: "b_bbbbbbbb01" },
          content: [
            {
              type: "heading",
              attrs: { blockId: "b_bbbbbbbb02", level: 2 },
              content: [{ type: "text", text: "nope" }],
            },
          ],
        },
      ],
    };
    expect(() => schema.nodeFromJSON(bad).check()).toThrow();

    const good = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "blockquote",
          attrs: { blockId: "b_bbbbbbbb03" },
          content: [
            p("b_bbbbbbbb04", "quoted"),
            {
              type: "orderedList",
              attrs: { blockId: "b_bbbbbbbb05", start: 1 },
              content: [
                {
                  type: "listItem",
                  attrs: { blockId: "b_bbbbbbbb06" },
                  content: [p("b_bbbbbbbb07", "item")],
                },
              ],
            },
          ],
        },
      ],
    };
    expect(() => schema.nodeFromJSON(good).check()).not.toThrow();
  });

  it("preserves bold + code + italic on the same text", () => {
    const json = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "paragraph",
          attrs: { blockId: "b_cccccccc01" },
          content: [
            {
              type: "text",
              text: "styled",
              marks: [
                { type: "bold" },
                { type: "code" },
                { type: "italic" },
              ],
            },
          ],
        },
      ],
    };

    const node = schema.nodeFromJSON(json);
    node.check();
    const para = node.toJSON().content[0];
    const marks = para.content[0].marks.map((m: { type: string }) => m.type);
    expect(marks.sort()).toEqual(["bold", "code", "italic"].sort());
  });

  it("preserves subscript + superscript on the same text", () => {
    const json = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "paragraph",
          attrs: { blockId: "b_dddddddd01" },
          content: [
            {
              type: "text",
              text: "x2",
              marks: [{ type: "subscript" }, { type: "superscript" }],
            },
          ],
        },
      ],
    };

    const node = schema.nodeFromJSON(json);
    node.check();
    const para = node.toJSON().content[0];
    const marks = para.content[0].marks.map((m: { type: string }) => m.type);
    expect(marks.sort()).toEqual(["subscript", "superscript"].sort());
  });

  it("rejects marked text inside a codeBlock", () => {
    const json = {
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "codeBlock",
          attrs: { blockId: "b_eeeeeeee01" },
          content: [
            {
              type: "text",
              text: "const x = 1;",
              marks: [{ type: "bold" }],
            },
          ],
        },
      ],
    };

    expect(() => schema.nodeFromJSON(json).check()).toThrow();
  });

  it("generateBlockId returns valid, unique ids and respects forbidden set", () => {
    const ids = new Set<string>();
    for (let i = 0; i < 1000; i++) {
      const id = generateBlockId();
      expect(id).toMatch(BLOCK_ID_PATTERN);
      ids.add(id);
    }
    expect(ids.size).toBe(1000);

    const forbidden = new Set(["x"]);
    for (let i = 0; i < 100; i++) {
      expect(forbidden.has(generateBlockId(forbidden))).toBe(false);
    }
  });
});
