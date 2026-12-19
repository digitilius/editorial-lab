// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { Editor, getSchema, type JSONContent } from "@tiptap/core";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { queryKeys } from "../api/queryKeys";
import { fromDocument, getTextEditorExtensions } from "../editor";
import { FindingAutoFixControl } from "./FindingAutoFixControl";
import type { Finding } from "./findingsApi";
import type { TrackedAnchor } from "./liveAnchorTracking";

const articleId = "00000000-0000-4000-8000-000000000135";
const findingId = "00000000-0000-4000-8000-000000000201";
const BLOCK_ID = "b_aaaaaaaa01";
const TEXT = "Первый абзац черновика";
const VERSION_ID = "00000000-0000-4000-8000-0000000000a2";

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

function autoFixFinding(overrides: Partial<Finding> = {}): Finding {
  return {
    id: findingId,
    type: "typography",
    severity: "mandatory",
    status: "open",
    title: "Тест",
    explanation: "Пояснение",
    autoFix: true,
    suggestion: { replace: "параграф" },
    anchors: [
      {
        versionId: VERSION_ID,
        blockId: BLOCK_ID,
        start: 7,
        end: 13,
        quote: TEXT.slice(7, 13),
        status: "exact",
      },
    ],
    ...overrides,
  };
}

function tracked(finding: Finding): TrackedAnchor[] {
  return [
    {
      findingId: finding.id,
      order: 0,
      severity: finding.severity,
      anchor: finding.anchors[0]!,
      from: pmOffset(7),
      to: pmOffset(13),
      point: false,
      live: "valid",
    },
  ];
}

function renderControl(
  finding: Finding,
  editor: Editor,
  editable = true,
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } }),
) {
  return render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <FindingAutoFixControl
          articleId={articleId}
          finding={finding}
          editor={editor}
          tracked={tracked(finding)}
          editable={editable}
        />
      </QueryClientProvider>
    </MantineProvider>,
  );
}

afterEach(() => {
  vi.restoreAllMocks();
  for (const editor of editors.splice(0)) editor.destroy();
});

describe("FindingAutoFixControl", () => {
  it("applies the fix and posts accept for an exact anchor", async () => {
    const editor = createEditor();
    const dispatchSpy = vi.spyOn(editor.view, "dispatch");
    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === `/api/v1/findings/${findingId}/decision`) {
        expect(await input.clone().json()).toEqual({ decision: "accept", remember: false });
        return jsonResponse(200, autoFixFinding({ status: "accepted" }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const invalidateSpy = vi.spyOn(queryClient, "invalidateQueries");

    renderControl(autoFixFinding(), editor, true, queryClient);
    fireEvent.click(screen.getByTestId("finding-autofix-apply"));

    await waitFor(() => expect(dispatchSpy).toHaveBeenCalled());
    await waitFor(() => expect(fetchMock).toHaveBeenCalled());
    await waitFor(() => {
      expect(invalidateSpy).toHaveBeenCalledWith({ queryKey: queryKeys.findingsAll(articleId) });
    });
  });

  it("requires confirmation before applying a relocated anchor", async () => {
    const editor = createEditor();
    const finding = autoFixFinding({
      anchors: [
        {
          versionId: VERSION_ID,
          blockId: BLOCK_ID,
          start: 7,
          end: 13,
          quote: TEXT.slice(7, 13),
          status: "relocated",
        },
      ],
    });
    vi.stubGlobal("fetch", vi.fn(async () => jsonResponse(200, finding)));

    renderControl(finding, editor);
    fireEvent.click(screen.getByTestId("finding-autofix-apply"));
    expect(screen.getByTestId("finding-autofix-confirm")).toBeInTheDocument();
    expect(screen.queryByText(/Якорь перепривязан/)).toBeInTheDocument();
  });

  it("hides controls when editable is false", () => {
    const editor = createEditor();
    renderControl(autoFixFinding(), editor, false);
    expect(screen.queryByTestId("finding-autofix-apply")).not.toBeInTheDocument();
  });

  it("shows a Russian error when accept fails after a successful apply", async () => {
    const editor = createEditor();
    const detail = "Сервер недоступен";
    const fetchMock = vi.fn(async (input: Request) => {
      if (new URL(input.url).pathname === `/api/v1/findings/${findingId}/decision`) {
        return problemResponse(500, JSON.stringify({ title: "Ошибка", status: 500, detail }));
      }
      return jsonResponse(404, { status: 404 });
    });
    vi.stubGlobal("fetch", fetchMock);

    renderControl(autoFixFinding(), editor);
    fireEvent.click(screen.getByTestId("finding-autofix-apply"));

    expect(
      await screen.findByText(`Правка применена в тексте, но не удалось сохранить решение: ${detail}`),
    ).toBeInTheDocument();
    expect(editor.getText()).toContain("параграф");
  });

  it("shows deletion preview for empty replacements", () => {
    const editor = createEditor();
    renderControl(autoFixFinding({ suggestion: { replace: "" } }), editor);
    expect(screen.getByTestId("finding-autofix-preview")).toHaveTextContent("«абзац » → «(удалить)»");
  });
});