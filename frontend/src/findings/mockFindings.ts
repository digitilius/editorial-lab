// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { JSONContent } from "@tiptap/core";
import { fromDocument, toDocument, type DocumentJson } from "../editor";
import type { Anchor, Finding, FindingsSource } from "./findingsSource";

export const SYNTHETIC_ARTICLE_ID = "00000000-0000-4000-8000-0000000000a1";
export const SYNTHETIC_VERSION_ID = "00000000-0000-4000-8000-0000000000a2";

function block(type: string, blockId: string, content: JSONContent[], attrs: Record<string, unknown> = {}): JSONContent {
  return { type, attrs: { blockId, ...attrs }, content };
}
const text = (value: string, marks?: JSONContent["marks"]): JSONContent => ({ type: "text", text: value, ...(marks ? { marks } : {}) });

const rawSyntheticDocument: JSONContent = {
  type: "doc", attrs: { schemaVersion: 1 }, content: [
    block("paragraph", "b_para000001", [
      text("Prefix "), text("marked", [{ type: "bold" }]), text(" "), text("😀", [{ type: "italic" }]),
      { type: "hardBreak" }, text("tail"),
    ]),
    block("bulletList", "b_list000001", [
      block("listItem", "b_item000001", [
        block("paragraph", "b_para000002", [text("Outer item")]),
        block("bulletList", "b_list000002", [
          block("listItem", "b_item000002", [
            block("paragraph", "b_para000003", [text("Nested target")]),
          ]),
        ]),
      ]),
    ]),
    block("codeBlock", "b_code000001", [text("const answer = 42;\nconsole.log(answer);")], { language: "ts" }),
    block("figure", "b_fig0000001", [
      { type: "image", attrs: { mediaId: "00000000-0000-4000-8000-000000000001", alt: "Synthetic diagram" } },
      block("figcaption", "b_cap0000001", [text("Figure caption")]),
    ]),
  ],
};
export const syntheticDocument: DocumentJson = toDocument(fromDocument(rawSyntheticDocument));

const blockTexts: Record<string, string> = {
  b_para000001: "Prefix marked 😀\ntail", b_para000002: "Outer item", b_para000003: "Nested target",
  b_code000001: "const answer = 42;\nconsole.log(answer);", b_cap0000001: "Figure caption",
};

function anchor(blockId: string, start: number, end: number, status: Anchor["status"] = "exact"): Anchor {
  const text = blockTexts[blockId]!;
  return { versionId: SYNTHETIC_VERSION_ID, blockId, start, end, status,
    quote: text.slice(start, end), prefix: text.slice(Math.max(0, start - 32), start), suffix: text.slice(end, end + 32) };
}

export const mockFindings: Finding[] = [
  { id: "00000000-0000-4000-8000-000000000101", type: "typography", severity: "mandatory", status: "open",
    title: "Проверить выделенный фрагмент", explanation: "Обязательная находка пересекается с рекомендательной.", autoFix: false,
    anchors: [anchor("b_para000001", 7, 16)] },
  { id: "00000000-0000-4000-8000-000000000102", type: "style", severity: "advisory", status: "inProgress",
    title: "Уточнить использование эмодзи", explanation: "Проверьте, уместен ли эмодзи в этом материале.", autoFix: false,
    anchors: [anchor("b_para000001", 14, 16)] },
  { id: "00000000-0000-4000-8000-000000000103", type: "comment", severity: "advisory", status: "open",
    title: "Добавить комментарий в конец абзаца", explanation: "Точечный якорь обозначает место для примечания.", autoFix: false,
    anchors: [anchor("b_para000001", 21, 21)] },
  { id: "00000000-0000-4000-8000-000000000104", type: "requirement", severity: "mandatory", status: "rejected",
    title: "Проверить требование в нескольких блоках", explanation: "Одно требование относится к трём фрагментам документа.", autoFix: false,
    anchors: [anchor("b_para000003", 7, 13), anchor("b_code000001", 6, 17), anchor("b_cap0000001", 7, 14)] },
  { id: "00000000-0000-4000-8000-000000000105", type: "glossary", severity: "advisory", status: "withdrawn",
    title: "Уточнить термин", explanation: "Фрагмент был перемещён, поэтому якорь перепривязан.", autoFix: false,
    anchors: [anchor("b_para000002", 6, 10, "relocated")] },
  { id: "00000000-0000-4000-8000-000000000106", type: "fact", severity: "advisory", status: "outdated",
    title: "Проверить удалённый факт", explanation: "Исходный блок удалён, а место утверждения потеряно.", autoFix: false, needsRecheck: true,
    anchors: [{ versionId: SYNTHETIC_VERSION_ID, blockId: "b_lost000001", start: 0, end: 6, quote: "Absent", prefix: "", suffix: "", status: "lost" }] },
  { id: "00000000-0000-4000-8000-000000000107", type: "ai_signal", severity: "advisory", status: "open",
    title: "Оценить текст в целом", explanation: "Сигнал относится ко всему документу, а не к отдельному фрагменту.", autoFix: false,
    anchors: [], placeNotFound: false },
  { id: "00000000-0000-4000-8000-000000000108", type: "gap", severity: "advisory", status: "accepted",
    title: "Уточнить место пробела", explanation: "Не удалось найти фрагмент, к которому относится рекомендация.", autoFix: false,
    anchors: [], placeNotFound: true },
];

export const mockFindingsSource: FindingsSource = {
  listFindings(articleId, filters = {}) {
    if (articleId !== SYNTHETIC_ARTICLE_ID || (filters.version ?? SYNTHETIC_VERSION_ID) !== SYNTHETIC_VERSION_ID) return Promise.resolve([]);
    return Promise.resolve(mockFindings.filter((finding) =>
      (filters.type === undefined || finding.type === filters.type) &&
      (filters.severity === undefined || finding.severity === filters.severity) &&
      (filters.status === undefined || finding.status === filters.status)));
  },
};
