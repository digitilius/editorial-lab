// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";

import {
  FindingMarginList,
  groupMarginFindings,
  marginCardNotes,
} from "./FindingMarginList";
import { mockFindings } from "./mockFindings";
import { filterPrototypeFindings } from "./prototypeFindingsFilter";

function renderList(findings = mockFindings, live = new Map<string, "valid" | "partial" | "changed">()) {
  return render(
    <MantineProvider>
      <FindingMarginList findings={findings} livePresentation={live} />
    </MantineProvider>,
  );
}

describe("groupMarginFindings", () => {
  it("partitions findings while preserving order within each bucket", () => {
    const filtered = filterPrototypeFindings(mockFindings, true);
    const groups = groupMarginFindings(filtered);
    expect(groups.anchored.map((f) => f.id.slice(-3))).toEqual(["101", "102", "103", "104", "105", "106"]);
    expect(groups.documentScope.map((f) => f.id.slice(-3))).toEqual(["107"]);
    expect(groups.placeNotFound.map((f) => f.id.slice(-3))).toEqual(["108"]);
  });
});

describe("marginCardNotes", () => {
  it("maps live, anchor, and recheck flags without scope labels", () => {
    const anchored = mockFindings[4]!;
    expect(marginCardNotes(anchored, undefined)).toEqual(["Якорь перепривязан"]);
    const lost = mockFindings[5]!;
    expect(marginCardNotes(lost, undefined)).toEqual(["Исходное место утрачено", "Требует перепроверки"]);
    expect(marginCardNotes(mockFindings[3]!, "partial")).toEqual(["Изменена часть фрагментов"]);
    expect(marginCardNotes(mockFindings[0]!, "changed")).toEqual(["Фрагмент изменён"]);
    expect(marginCardNotes(mockFindings[6]!, undefined)).toEqual([]);
    expect(marginCardNotes(mockFindings[7]!, undefined)).toEqual([]);
  });
});

describe("FindingMarginList", () => {
  it("renders explanations, section headings when non-empty, and omits empty sections", () => {
    renderList(filterPrototypeFindings(mockFindings, false));
    expect(screen.getByText("Обязательная находка пересекается с рекомендательной.")).toBeInTheDocument();
    expect(screen.getByTestId("margin-section-document")).toHaveTextContent("К тексту в целом");
    expect(screen.queryByTestId("margin-section-place-not-found")).not.toBeInTheDocument();
    const cards = screen.getAllByTestId(/^finding-card-/);
    expect(cards.map((el) => el.getAttribute("data-testid"))).toEqual([
      "finding-card-101",
      "finding-card-102",
      "finding-card-103",
      "finding-card-107",
    ]);
  });

  it("shows the place-not-found section when toggle-filtered list includes it", () => {
    renderList(filterPrototypeFindings(mockFindings, true));
    expect(screen.getByTestId("margin-section-place-not-found")).toBeInTheDocument();
    const section = screen.getByTestId("margin-section-document");
    const placeSection = screen.getByTestId("margin-section-place-not-found");
    expect(section.compareDocumentPosition(placeSection) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(placeSection.compareDocumentPosition(screen.getByTestId("finding-card-108")) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it("fades only cards with live changed, not partial or valid", () => {
    const live = new Map([
      [mockFindings[0]!.id, "changed" as const],
      [mockFindings[3]!.id, "partial" as const],
    ]);
    renderList(filterPrototypeFindings(mockFindings, true), live);
    expect(screen.getByTestId("finding-card-101")).toHaveAttribute("data-faded", "true");
    expect(screen.getByTestId("finding-card-104")).toHaveAttribute("data-faded", "false");
  });
});