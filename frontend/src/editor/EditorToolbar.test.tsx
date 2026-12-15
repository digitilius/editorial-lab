// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { Editor } from "@tiptap/core";
import type { Node as ProseMirrorNode } from "@tiptap/pm/model";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { act } from "react";
import { afterEach, describe, expect, it } from "vitest";

import { BLOCK_ID_PATTERN } from "./contract";
import { EditorToolbar } from "./EditorToolbar";
import { getTextEditorExtensions } from "./extensions";
import { fromDocument, toDocument } from "./mapping";

const editors: Editor[] = [];
const toolbarLabels = [
  "Жирный",
  "Курсив",
  "Код",
  "Зачёркнутый",
  "Нижний индекс",
  "Верхний индекс",
  "Ссылка",
  "Заголовок 1",
  "Заголовок 2",
  "Заголовок 3",
  "Заголовок 4",
  "Маркированный список",
  "Нумерованный список",
  "Цитата",
  "Блок кода",
  "Горизонтальная линия",
  "Отменить",
  "Повторить",
];

function createEditor(): Editor {
  const editor = new Editor({
    extensions: getTextEditorExtensions({ undoRedo: true }),
    content: fromDocument({
      type: "doc",
      attrs: { schemaVersion: 1 },
      content: [
        {
          type: "paragraph",
          attrs: { blockId: "b_toolbar001" },
          content: [{ type: "text", text: "Some text" }],
        },
      ],
    }),
  });
  editor.commands.setTextSelection({ from: 1, to: 5 });
  editors.push(editor);
  return editor;
}

function setup({ readOnly = false }: { readOnly?: boolean } = {}) {
  const editor = createEditor();
  const user = userEvent.setup();
  render(
    <MantineProvider>
      <EditorToolbar editor={editor} readOnly={readOnly} />
    </MantineProvider>,
  );
  return { editor, user };
}

function descendants(editor: Editor, type: string): ProseMirrorNode[] {
  const result: ProseMirrorNode[] = [];
  editor.state.doc.descendants((node) => {
    if (node.type.name === type) result.push(node);
  });
  return result;
}

function hasMark(editor: Editor, type: string, href?: string): boolean {
  return descendants(editor, "text").some((node) =>
    node.marks.some(
      (mark) => mark.type.name === type && (href === undefined || mark.attrs.href === href),
    ),
  );
}

function expectContract(editor: Editor): void {
  expect(() => toDocument(editor.getJSON())).not.toThrow();
  const ids: string[] = [];
  editor.state.doc.descendants((node) => {
    if (node.type.spec.attrs?.blockId === undefined) return;
    expect(node.attrs.blockId).toMatch(BLOCK_ID_PATTERN);
    ids.push(node.attrs.blockId as string);
  });
  expect(new Set(ids).size).toBe(ids.length);
}

async function clickButton(user: ReturnType<typeof userEvent.setup>, label: string): Promise<void> {
  await user.click(screen.getByRole("button", { name: label }));
}

afterEach(() => {
  for (const editor of editors.splice(0)) editor.destroy();
});

describe("EditorToolbar", () => {
  it.each([
    ["Жирный", "bold"],
    ["Курсив", "italic"],
    ["Код", "code"],
    ["Зачёркнутый", "strike"],
    ["Нижний индекс", "subscript"],
    ["Верхний индекс", "superscript"],
  ])("applies %s and preserves the document contract", async (label, mark) => {
    const { editor, user } = setup();

    await clickButton(user, label);

    expect(hasMark(editor, mark)).toBe(true);
    expectContract(editor);
  });

  it("adds and removes a link through the inline form", async () => {
    const { editor, user } = setup();

    await clickButton(user, "Ссылка");
    const input = await screen.findByLabelText("Адрес ссылки");
    await user.type(input, "https://example.com");
    await clickButton(user, "Применить");

    expect(hasMark(editor, "link", "https://example.com")).toBe(true);
    expectContract(editor);

    await clickButton(user, "Ссылка");
    const editInput = await screen.findByLabelText("Адрес ссылки");
    await user.clear(editInput);
    await clickButton(user, "Применить");

    expect(hasMark(editor, "link")).toBe(false);
    expectContract(editor);
  });

  it("rejects a javascript link with a Russian error", async () => {
    const { editor, user } = setup();

    await clickButton(user, "Ссылка");
    const input = await screen.findByLabelText("Адрес ссылки");
    await user.type(input, "javascript:alert(1)");
    await clickButton(user, "Применить");

    expect(await screen.findByText("Только ссылки http, https или mailto")).toBeInTheDocument();
    expect(hasMark(editor, "link")).toBe(false);
    expect(input).toHaveValue("javascript:alert(1)");
    expectContract(editor);
  });

  it.each([1, 2, 3, 4])("applies heading level %i", async (level) => {
    const { editor, user } = setup();

    await clickButton(user, `Заголовок ${level}`);

    expect(descendants(editor, "heading").some((node) => node.attrs.level === level)).toBe(true);
    expectContract(editor);
  });

  it.each([
    ["Маркированный список", "bulletList"],
    ["Нумерованный список", "orderedList"],
    ["Цитата", "blockquote"],
    ["Блок кода", "codeBlock"],
    ["Горизонтальная линия", "horizontalRule"],
  ])("applies %s and preserves unique block ids", async (label, nodeType) => {
    const { editor, user } = setup();

    await clickButton(user, label);

    expect(descendants(editor, nodeType).length).toBeGreaterThan(0);
    expectContract(editor);
  });

  it("undoes and redoes bold formatting", async () => {
    const { editor, user } = setup();

    await clickButton(user, "Жирный");
    expect(hasMark(editor, "bold")).toBe(true);
    await clickButton(user, "Отменить");
    expect(hasMark(editor, "bold")).toBe(false);
    expectContract(editor);

    await clickButton(user, "Повторить");
    expect(hasMark(editor, "bold")).toBe(true);
    expectContract(editor);
  });

  it("disables every button in read-only mode", () => {
    setup({ readOnly: true });

    for (const label of toolbarLabels) {
      expect(screen.getByRole("button", { name: label })).toBeDisabled();
    }
  });

  it("disables every button when the editor becomes non-editable", async () => {
    const { editor } = setup();

    act(() => editor.setEditable(false));

    await waitFor(() => {
      for (const label of toolbarLabels) {
        expect(screen.getByRole("button", { name: label })).toBeDisabled();
      }
    });
  });

  it("does not add a mark for Mod-u and keeps the document serializable", () => {
    const { editor } = setup();

    fireEvent.keyDown(editor.view.dom, { key: "u", code: "KeyU", ctrlKey: true });

    expect(descendants(editor, "text").every((node) => node.marks.length === 0)).toBe(true);
    expect(() => toDocument(editor.getJSON())).not.toThrow();
  });
});
