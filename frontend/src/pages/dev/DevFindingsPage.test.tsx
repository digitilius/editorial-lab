// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { Editor } from "@tiptap/core";
import { MantineProvider, Switch } from "@mantine/core";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { useCallback, useLayoutEffect, useMemo, useState } from "react";
import { describe, expect, it, vi } from "vitest";

import type { FindingLivePresentation } from "../../findings/findingDecorations";
import { FindingMarginList } from "../../findings/FindingMarginList";
import { activateFindingInEditor, isFindingNavigable } from "../../findings/findingSelection";
import { mockFindings } from "../../findings/mockFindings";
import type { TrackedAnchor } from "../../findings/liveAnchorTracking";
import { filterPrototypeFindings } from "../../findings/prototypeFindingsFilter";
import { DevFindingsPage } from "./DevFindingsPage";
import { FindingsPrototypeEditor } from "./FindingsPrototypeEditor";

function renderPage() {
  return render(
    <MantineProvider>
      <DevFindingsPage />
    </MantineProvider>,
  );
}

function TwoWaySelectionFixture({ onEditorReady }: { onEditorReady?: (editor: Editor | null) => void }) {
  const [livePresentation, setLivePresentation] = useState<ReadonlyMap<string, FindingLivePresentation>>(() => new Map());
  const [tracked, setTracked] = useState<readonly TrackedAnchor[]>([]);
  const [selectedFindingId, setSelectedFindingId] = useState<string | null>(null);
  const [editor, setEditor] = useState<Editor | null>(null);
  const findings = useMemo(() => filterPrototypeFindings(mockFindings, false), []);

  const onPresentationChange = useCallback(
    (snapshot: {
      livePresentation: ReadonlyMap<string, FindingLivePresentation>;
      tracked: TrackedAnchor[];
      selectedFindingId: string | null;
    }) => {
      setLivePresentation(snapshot.livePresentation);
      setTracked(snapshot.tracked);
      setSelectedFindingId(snapshot.selectedFindingId);
    },
    [],
  );

  const handleEditorReady = useCallback(
    (instance: Editor | null) => {
      setEditor(instance);
      onEditorReady?.(instance);
    },
    [onEditorReady],
  );

  const handleCardActivate = useCallback(
    (findingId: string) => {
      if (!editor) return;
      const finding = findings.find((entry) => entry.id === findingId);
      if (!finding || !isFindingNavigable(finding, tracked)) return;
      activateFindingInEditor(editor, findingId, tracked);
    },
    [editor, findings, tracked],
  );

  useLayoutEffect(() => {
    if (!selectedFindingId) return;
    const card = document.querySelector<HTMLElement>(`[data-testid="finding-card-${selectedFindingId.slice(-3)}"]`);
    card?.scrollIntoView?.({ block: "nearest" });
  }, [selectedFindingId]);

  const advisoryId = mockFindings.find((finding) => finding.id.endsWith("102"))!.id;

  return (
    <>
      <button
        type="button"
        data-testid="editor-select-102"
        onClick={() => editor?.commands.selectFinding(advisoryId)}
      >
        Select 102
      </button>
      <FindingsPrototypeEditor
        findings={findings}
        onPresentationChange={onPresentationChange}
        onEditorReady={handleEditorReady}
      />
      <FindingMarginList
        findings={findings}
        livePresentation={livePresentation}
        tracked={tracked}
        selectedFindingId={selectedFindingId}
        onCardActivate={handleCardActivate}
      />
    </>
  );
}

function findingIdsInDom(): string[] {
  return [
    ...new Set(
      [...document.querySelectorAll("[data-finding]")]
        .map((element) => element.getAttribute("data-finding"))
        .filter((id): id is string => id !== null),
    ),
  ].sort();
}

const activeTitles = [
  "Проверить выделенный фрагмент",
  "Уточнить использование эмодзи",
  "Добавить комментарий в конец абзаца",
  "Оценить текст в целом",
];

const hiddenTitles = [
  "Проверить требование в нескольких блоках",
  "Уточнить термин",
  "Проверить удалённый факт",
  "Уточнить место пробела",
];

describe("DevFindingsPage", () => {
  it("shows the mock banner, editor fixture, default cards, and finding highlights", async () => {
    renderPage();
    expect(screen.getByText("Прототип на моках — изменения не сохраняются")).toBeInTheDocument();
    await waitFor(() => expect(screen.getByText("Nested target")).toBeInTheDocument());
    for (const title of activeTitles) expect(screen.getByText(title)).toBeInTheDocument();
    for (const title of hiddenTitles) expect(screen.queryByText(title)).not.toBeInTheDocument();
    expect(screen.getByTestId("margin-section-document")).toBeInTheDocument();
    expect(screen.queryByTestId("margin-section-place-not-found")).not.toBeInTheDocument();
    expect(screen.getByText("Сигнал относится ко всему документу, а не к отдельному фрагменту.")).toBeInTheDocument();
    await waitFor(() => {
      expect(document.querySelectorAll("[data-finding]").length).toBeGreaterThan(0);
      expect(findingIdsInDom()).toEqual([
        "00000000-0000-4000-8000-000000000101",
        "00000000-0000-4000-8000-000000000102",
        "00000000-0000-4000-8000-000000000103",
      ]);
    });
  });

  it("uses flow layout below the narrow breakpoint", async () => {
    const matchMedia = vi.spyOn(window, "matchMedia").mockImplementation((query: string) => ({
      matches: query.includes("max-width"),
      media: query,
      onchange: null,
      addListener: () => {},
      removeListener: () => {},
      addEventListener: () => {},
      removeEventListener: () => {},
      dispatchEvent: () => false,
    }));
    try {
      renderPage();
      await waitFor(() => expect(screen.getByText("Nested target")).toBeInTheDocument());
      const layout = screen.getByTestId("findings-layout");
      expect(layout).toHaveAttribute("data-layout-mode", "flow");
      expect(screen.queryByTestId("findings-margin-lane")).not.toBeInTheDocument();
      const card = screen.getByTestId("finding-card-101");
      expect(card).not.toHaveStyle({ position: "absolute" });
    } finally {
      matchMedia.mockRestore();
    }
  });

  it("shows every status and note variants when the toggle is on", async () => {
    renderPage();
    await waitFor(() => expect(screen.getByText("Nested target")).toBeInTheDocument());
    fireEvent.click(screen.getByLabelText("Показать все статусы"));
    for (const title of [...activeTitles, ...hiddenTitles]) expect(screen.getByText(title)).toBeInTheDocument();
    expect(screen.getByText("Якорь перепривязан")).toBeInTheDocument();
    expect(screen.getByText("Исходное место утрачено")).toBeInTheDocument();
    expect(screen.getByText("Требует перепроверки")).toBeInTheDocument();
    expect(screen.getAllByText("К тексту в целом")).toHaveLength(1);
    expect(screen.getAllByText("Место не найдено")).toHaveLength(1);
    expect(
      screen.getByTestId("margin-section-document").compareDocumentPosition(screen.getByTestId("finding-card-107")) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(
      screen
        .getByTestId("margin-section-place-not-found")
        .compareDocumentPosition(screen.getByTestId("finding-card-108")) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    await waitFor(() => {
      expect(findingIdsInDom()).toEqual([
        "00000000-0000-4000-8000-000000000101",
        "00000000-0000-4000-8000-000000000102",
        "00000000-0000-4000-8000-000000000103",
        "00000000-0000-4000-8000-000000000104",
        "00000000-0000-4000-8000-000000000105",
      ]);
      expect(document.querySelectorAll('[data-finding="00000000-0000-4000-8000-000000000104"]').length).toBe(3);
    });
  });

  it("toggles edit mode on the page and keeps card selection in read-only", async () => {
    const scrollSpy = vi.spyOn(HTMLElement.prototype, "scrollIntoView").mockImplementation(() => {});
    try {
      renderPage();
      await waitFor(() => expect(screen.getByText("Nested target")).toBeInTheDocument());
      const proseMirror = document.querySelector(".ProseMirror");
      expect(proseMirror).toBeTruthy();

      const editSwitch = screen.getByLabelText("Режим правок");
      expect(editSwitch).toBeChecked();
      await waitFor(() => expect(proseMirror).toHaveAttribute("contenteditable", "true"));

      fireEvent.click(editSwitch);
      expect(editSwitch).not.toBeChecked();
      await waitFor(() => expect(proseMirror).toHaveAttribute("contenteditable", "false"));

      const advisory = mockFindings.find((finding) => finding.id.endsWith("102"))!;
      await waitFor(() => expect(screen.getByTestId("finding-card-102")).toHaveAttribute("role", "button"));
      fireEvent.click(screen.getByTestId("finding-card-102"));
      await waitFor(() => {
        expect(document.querySelector(`[data-finding="${advisory.id}"].finding--selected`)).toBeTruthy();
      });

      fireEvent.click(editSwitch);
      expect(editSwitch).toBeChecked();
      await waitFor(() => expect(proseMirror).toHaveAttribute("contenteditable", "true"));
    } finally {
      scrollSpy.mockRestore();
    }
  });

  it("keeps edited document text when edit mode is toggled off and on", async () => {
    let editor: Editor | null = null;
    const findings = filterPrototypeFindings(mockFindings, false);

    function EditModeHarness() {
      const [editable, setEditable] = useState(true);
      return (
        <>
          <Switch
            label="Режим правок"
            checked={editable}
            onChange={(event) => setEditable(event.currentTarget.checked)}
          />
          <FindingsPrototypeEditor
            findings={findings}
            editable={editable}
            onEditorReady={(instance) => {
              editor = instance;
            }}
          />
        </>
      );
    }

    render(
      <MantineProvider>
        <EditModeHarness />
      </MantineProvider>,
    );
    await waitFor(() => expect(screen.getByText("Nested target")).toBeInTheDocument());
    await waitFor(() => expect(editor).not.toBeNull());

    editor!.commands.insertContent("dev-edit-marker");
    expect(editor!.getText()).toContain("dev-edit-marker");

    const editSwitch = screen.getByLabelText("Режим правок");
    fireEvent.click(editSwitch);
    await waitFor(() => expect(document.querySelector(".ProseMirror")).toHaveAttribute("contenteditable", "false"));
    expect(editor!.getText()).toContain("dev-edit-marker");

    fireEvent.click(editSwitch);
    await waitFor(() => expect(document.querySelector(".ProseMirror")).toHaveAttribute("contenteditable", "true"));
    expect(editor!.getText()).toContain("dev-edit-marker");
  });

  it("syncs highlight selection to the margin card and card activation to the editor highlight", async () => {
    const scrollSpy = vi.spyOn(HTMLElement.prototype, "scrollIntoView").mockImplementation(() => {});
    try {
      renderPage();
      await waitFor(() => expect(screen.getByText("Nested target")).toBeInTheDocument());

      const advisory = mockFindings.find((finding) => finding.id.endsWith("102"))!;
      const proseMirror = document.querySelector(".ProseMirror");
      expect(proseMirror).toBeTruthy();

      await waitFor(() => {
        const card = screen.getByTestId("finding-card-102");
        expect(card).toHaveAttribute("role", "button");
      });

      fireEvent.click(screen.getByTestId("finding-card-102"));
      await waitFor(() => {
        const selected = document.querySelector(`[data-finding="${advisory.id}"].finding--selected`);
        expect(selected).toBeTruthy();
      });
      expect(screen.getByTestId("finding-card-102")).toHaveAttribute("aria-pressed", "true");
      expect(scrollSpy).toHaveBeenCalled();

      const documentCard = screen.getByTestId("finding-card-107");
      const beforeDoc = proseMirror?.querySelectorAll(".finding--selected").length ?? 0;
      fireEvent.click(documentCard);
      expect(documentCard).not.toHaveAttribute("role", "button");
      expect(proseMirror?.querySelectorAll(".finding--selected").length ?? 0).toBe(beforeDoc);

      await waitFor(() => expect(proseMirror?.contains(document.activeElement)).toBe(true));
    } finally {
      scrollSpy.mockRestore();
    }
  });

  it("selects the margin card when the editor finding selection changes", async () => {
    const scrollSpy = vi.spyOn(HTMLElement.prototype, "scrollIntoView").mockImplementation(() => {});
    let capturedEditor: Editor | null = null;
    try {
      render(
        <MantineProvider>
          <TwoWaySelectionFixture onEditorReady={(editor) => { capturedEditor = editor; }} />
        </MantineProvider>,
      );
      await waitFor(() => expect(screen.getByText("Nested target")).toBeInTheDocument());
      await waitFor(() => expect(capturedEditor).not.toBeNull());
      await waitFor(() => expect(screen.getByTestId("finding-card-102")).toHaveAttribute("role", "button"));

      const before = capturedEditor!.getJSON();
      let updates = 0;
      capturedEditor!.on("update", () => updates++);
      fireEvent.click(screen.getByTestId("editor-select-102"));
      expect(capturedEditor!.getJSON()).toEqual(before);
      expect(updates).toBe(0);

      await waitFor(() => expect(screen.getByTestId("finding-card-102")).toHaveAttribute("aria-pressed", "true"));
      expect(scrollSpy).toHaveBeenCalled();
    } finally {
      scrollSpy.mockRestore();
    }
  });
});