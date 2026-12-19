// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { Editor, getSchema, type JSONContent } from "@tiptap/core";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { queryKeys } from "../api/queryKeys";
import { fromDocument, getTextEditorExtensions } from "../editor";
import { CreateFindingModal } from "./CreateFindingModal";
import type { Finding } from "./findingsApi";
import { extractSelectionAnchor } from "./selectionAnchor";

const articleId = "00000000-0000-4000-8000-000000000135";
const BLOCK_ID = "b_aaaaaaaa01";
const TEXT = "Первый абзац черновика";

const paragraphDoc: JSONContent = {
  type: "doc",
  attrs: { schemaVersion: 1 },
  content: [
    {
      type: "paragraph",
      attrs: { blockId: BLOCK_ID },
      content: [{ type: "text", text: TEXT }],
    },
  ],
};

const editors: Editor[] = [];

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const problemResponse = (status: number, body: string) =>
  new Response(body, {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

function createEditor(): Editor {
  const editor = new Editor({
    extensions: getTextEditorExtensions({ undoRedo: true, uniqueBlockId: false }),
    content: fromDocument(paragraphDoc),
    editable: true,
  });
  editors.push(editor);
  return editor;
}

function pmOffset(blockOffset: number): number {
  const doc = getSchema(getTextEditorExtensions()).nodeFromJSON(fromDocument(paragraphDoc));
  let blockPos = 0;
  doc.descendants((node, pos) => {
    if (node.attrs.blockId === BLOCK_ID) blockPos = pos;
  });
  return blockPos + 1 + blockOffset;
}

function createdFinding(): Finding {
  return {
    id: "00000000-0000-4000-8000-000000000301",
    type: "comment",
    severity: "advisory",
    status: "open",
    title: "Новое",
    autoFix: false,
    anchors: [],
  };
}

function renderModal(
  initialAnchor: ReturnType<typeof extractSelectionAnchor>,
  opened = true,
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } }),
  formKey = 1,
) {
  const onClose = vi.fn();
  const view = render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <CreateFindingModal
          articleId={articleId}
          opened={opened}
          onClose={onClose}
          initialAnchor={initialAnchor}
          formKey={formKey}
        />
      </QueryClientProvider>
    </MantineProvider>,
  );
  return { ...view, onClose, queryClient };
}

afterEach(() => {
  for (const editor of editors.splice(0)) {
    editor.destroy();
  }
  vi.restoreAllMocks();
});

describe("CreateFindingModal", () => {
  it("posts anchored finding when selection is present", async () => {
    const editor = createEditor();
    editor.commands.setTextSelection({ from: pmOffset(0), to: pmOffset(6) });
    const initialAnchor = extractSelectionAnchor(editor);

    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === `/api/v1/articles/${articleId}/findings`) {
        const body = await input.clone().json();
        expect(body).toEqual({
          type: "comment",
          severity: "advisory",
          title: "Заголовок",
          anchors: [{ blockId: BLOCK_ID, start: 0, end: 6 }],
        });
        expect(body).not.toHaveProperty("quote");
        return jsonResponse(201, createdFinding());
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const { queryClient } = renderModal(initialAnchor);
    const invalidateSpy = vi.spyOn(queryClient, "invalidateQueries");

    fireEvent.change(screen.getByTestId("create-finding-title"), { target: { value: "Заголовок" } });
    fireEvent.click(screen.getByTestId("create-finding-submit"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    await waitFor(() => {
      expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: queryKeys.findingsAll(articleId) });
    });
  });

  it("omits anchors when document-level is toggled on", async () => {
    const editor = createEditor();
    editor.commands.setTextSelection({ from: pmOffset(0), to: pmOffset(6) });
    const initialAnchor = extractSelectionAnchor(editor);

    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === `/api/v1/articles/${articleId}/findings`) {
        expect(await input.clone().json()).toEqual({
          type: "comment",
          severity: "advisory",
          title: "Без якоря",
        });
        return jsonResponse(201, createdFinding());
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderModal(initialAnchor);
    fireEvent.click(screen.getByTestId("create-finding-document-level"));
    fireEvent.change(screen.getByTestId("create-finding-title"), { target: { value: "Без якоря" } });
    fireEvent.click(screen.getByTestId("create-finding-submit"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
  });

  it("posts without anchors when there is no selection snapshot", async () => {
    const editor = createEditor();
    editor.commands.setTextSelection({ from: 1, to: 1 });

    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === `/api/v1/articles/${articleId}/findings`) {
        expect(await input.clone().json()).toEqual({
          type: "comment",
          severity: "advisory",
          title: "Документ",
        });
        return jsonResponse(201, createdFinding());
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderModal(extractSelectionAnchor(editor));
    fireEvent.change(screen.getByTestId("create-finding-title"), { target: { value: "Документ" } });
    fireEvent.click(screen.getByTestId("create-finding-submit"));

    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
  });

  it("shows version hint on 422 and keeps the modal open", async () => {
    const editor = createEditor();
    editor.commands.setTextSelection({ from: pmOffset(0), to: pmOffset(6) });
    const initialAnchor = extractSelectionAnchor(editor);

    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === `/api/v1/articles/${articleId}/findings`) {
        return problemResponse(
          422,
          JSON.stringify({
            type: "about:blank",
            title: "Unprocessable Entity",
            status: 422,
            detail: "anchors require a committed article version",
          }),
        );
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    const { onClose } = renderModal(initialAnchor);
    fireEvent.change(screen.getByTestId("create-finding-title"), { target: { value: "Якорь" } });
    fireEvent.click(screen.getByTestId("create-finding-submit"));

    await waitFor(() => {
      expect(
        screen.getByText("Чтобы привязать замечание к фрагменту, сначала зафиксируйте версию"),
      ).toBeInTheDocument();
    });
    expect(onClose).not.toHaveBeenCalled();
  });
});