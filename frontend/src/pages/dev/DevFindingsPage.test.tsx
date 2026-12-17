// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";

import { DevFindingsPage } from "./DevFindingsPage";

function renderPage() {
  return render(
    <MantineProvider>
      <DevFindingsPage />
    </MantineProvider>,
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
});