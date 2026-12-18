// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { Editor } from "@tiptap/core";
import { act, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

import { findingDecorationsPluginKey } from "../findings/findingDecorations";
import { mockFindings } from "../findings/mockFindings";
import type { DocumentJson } from "./index";
import { ArticleEditor } from "./ArticleEditor";
import { DocumentMappingError } from "./errors";

const articleId = "00000000-0000-4000-8000-000000000142";
const initialDoc = {
  type: "doc",
  attrs: { schemaVersion: 1 },
  content: [
    {
      type: "paragraph",
      attrs: { blockId: "b_editor0001" },
      content: [{ type: "text", text: "Исходный текст" }],
    },
  ],
};

function jsonResponse(body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status: 200,
    headers: { "Content-Type": "application/json" },
  });
}

function lastUpdateListener(onSpy: ReturnType<typeof vi.spyOn>) {
  const index = onSpy.mock.calls.findLastIndex(
    ([name]: [unknown, ...unknown[]]) => name === "update",
  );
  expect(index).toBeGreaterThanOrEqual(0);
  return {
    editor: onSpy.mock.contexts[index] as Editor,
    handler: onSpy.mock.calls[index]![1] as () => void,
  };
}

function renderEditor(
  onChange: (doc: DocumentJson) => void,
  onMappingError: (error: DocumentMappingError) => void,
  editable = true,
) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const view = (canEdit: boolean) => (
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <ArticleEditor
          articleId={articleId}
          doc={initialDoc}
          editable={canEdit}
          onChange={onChange}
          onMappingError={onMappingError}
        />
      </QueryClientProvider>
    </MantineProvider>
  );
  const utils = render(view(editable));
  return { ...utils, rerenderEditable: (canEdit: boolean) => utils.rerender(view(canEdit)) };
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("ArticleEditor autosave events", () => {
  it("emits mapped contract JSON and unsubscribes on unmount", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => jsonResponse([])),
    );
    const onSpy = vi.spyOn(Editor.prototype, "on");
    const offSpy = vi.spyOn(Editor.prototype, "off");
    const onChange = vi.fn();
    const view = renderEditor(onChange, vi.fn());
    await screen.findByText("Исходный текст");
    const { handler } = lastUpdateListener(onSpy);

    act(() => handler());

    expect(onChange).toHaveBeenCalledExactlyOnceWith(initialDoc);
    view.unmount();
    expect(offSpy).toHaveBeenCalledWith("update", handler);
  });

  it("removes the update subscription when the editor becomes read-only", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => jsonResponse([])),
    );
    const onSpy = vi.spyOn(Editor.prototype, "on");
    const onChange = vi.fn();
    const view = renderEditor(onChange, vi.fn());
    await screen.findByText("Исходный текст");
    const { editor, handler } = lastUpdateListener(onSpy);
    act(() => handler());
    expect(onChange).toHaveBeenCalledTimes(1);

    view.rerenderEditable(false);
    act(() => {
      editor.emit("update", { editor, transaction: editor.state.tr, appendedTransactions: [] });
    });
    expect(onChange).toHaveBeenCalledTimes(1);
  });

  it("reports DocumentMappingError without emitting an invalid document", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => jsonResponse([])),
    );
    const onSpy = vi.spyOn(Editor.prototype, "on");
    const onChange = vi.fn();
    const onMappingError = vi.fn();
    renderEditor(onChange, onMappingError);
    await screen.findByText("Исходный текст");
    const { editor, handler } = lastUpdateListener(onSpy);
    vi.spyOn(editor, "getJSON").mockReturnValue({
      type: "paragraph",
    } as unknown as ReturnType<Editor["getJSON"]>);

    act(() => handler());

    expect(onChange).not.toHaveBeenCalled();
    expect(onMappingError).toHaveBeenCalledExactlyOnceWith(expect.any(DocumentMappingError));
    expect(onMappingError.mock.calls[0]?.[0].message).toBe('Root node type must be "doc".');
  });
});

describe("ArticleEditor findings", () => {
  const paragraphWithSyntheticBlock = {
    type: "doc",
    attrs: { schemaVersion: 1 },
    content: [
      {
        type: "paragraph",
        attrs: { blockId: "b_para000001" },
        content: [
          { type: "text", text: "Prefix " },
          { type: "text", text: "marked", marks: [{ type: "bold" }] },
          { type: "text", text: " 😀" },
        ],
      },
    ],
  };

  function renderFindingsEditor(
    props: {
      findings?: typeof mockFindings;
      onPresentationChange?: (snapshot: unknown) => void;
      onEditorReady?: (editor: Editor | null) => void;
    } = {},
  ) {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const shell = (findings?: typeof mockFindings) => (
      <MantineProvider>
        <QueryClientProvider client={queryClient}>
          <ArticleEditor
            articleId={articleId}
            doc={paragraphWithSyntheticBlock}
            editable
            findings={findings ?? props.findings}
            onPresentationChange={props.onPresentationChange}
            onEditorReady={props.onEditorReady}
          />
        </QueryClientProvider>
      </MantineProvider>
    );
    const utils = render(shell());
    return {
      ...utils,
      rerenderFindings: (findings: typeof mockFindings) => utils.rerender(shell(findings)),
    };
  }

  it("applies findings via setFindings and updates when the prop changes", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => jsonResponse([])),
    );
    let editor: Editor | null = null;
    const slice = mockFindings.filter((finding) => finding.id.endsWith("101"));
    const view = renderFindingsEditor({
      findings: slice,
      onEditorReady: (instance) => {
        editor = instance;
      },
    });
    await screen.findByText("marked");

    await waitFor(() => {
      expect(editor).not.toBeNull();
      expect(findingDecorationsPluginKey.getState(editor!.state)?.findings).toHaveLength(1);
      expect(document.querySelectorAll(".finding").length).toBeGreaterThan(0);
    });

    const decorationCount = () =>
      findingDecorationsPluginKey.getState(editor!.state)!.decorations.find().length;

    const countWithOne = decorationCount();
    view.rerenderFindings(mockFindings);

    await waitFor(() => {
      expect(decorationCount()).toBeGreaterThan(countWithOne);
    });
  });

  it("calls onEditorReady with editor then null on unmount", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => jsonResponse([])),
    );
    const onEditorReady = vi.fn();
    const view = renderFindingsEditor({ onEditorReady });
    await screen.findByText("marked");
    await waitFor(() => {
      expect(onEditorReady).toHaveBeenCalledWith(expect.any(Editor));
    });
    view.unmount();
    expect(onEditorReady).toHaveBeenLastCalledWith(null);
  });

  it("notifies onPresentationChange on mount and after selectFinding", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => jsonResponse([])),
    );
    const mandatory = mockFindings.find((finding) => finding.id.endsWith("101"))!;
    let editor: Editor | null = null;
    const onPresentationChange = vi.fn();
    renderFindingsEditor({
      findings: [mandatory],
      onPresentationChange,
      onEditorReady: (instance) => {
        editor = instance;
      },
    });
    await screen.findByText("marked");
    await waitFor(() => {
      expect(onPresentationChange.mock.calls.length).toBeGreaterThan(0);
      expect(editor).not.toBeNull();
    });
    const callsBefore = onPresentationChange.mock.calls.length;

    act(() => {
      editor!.commands.selectFinding(mandatory.id);
    });
    await waitFor(() => {
      expect(onPresentationChange.mock.calls.length).toBeGreaterThan(callsBefore);
    });
  });
});
