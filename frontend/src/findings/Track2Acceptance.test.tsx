// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { MantineProvider } from "@mantine/core";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { Editor } from "@tiptap/core";
import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { afterEach, describe, expect, it, vi } from "vitest";

import type { components } from "../api/schema";
import { ArticlePage } from "../pages/ArticlePage";
import type { CheckRun, Discussion, Finding, RunRequest } from "./findingsApi";

const articleId = "00000000-0000-4000-8000-000000000135";
const versionId = "00000000-0000-4000-8000-0000000000a2";
const findingId1 = "00000000-0000-4000-8000-000000000201";
const findingId2 = "00000000-0000-4000-8000-000000000202";
const findingId3 = "00000000-0000-4000-8000-000000000203";
const findingId4 = "00000000-0000-4000-8000-000000000204";
const findingId5 = "00000000-0000-4000-8000-000000000205";
const discussionRootId = "00000000-0000-4000-8000-000000000301";
const discussionReplyId = "00000000-0000-4000-8000-000000000302";
const mediaPath = `/api/v1/articles/${articleId}/media`;
const findingsPath = `/api/v1/articles/${articleId}/findings`;
const runsPath = `/api/v1/articles/${articleId}/runs`;

const jsonResponse = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

type Me = components["schemas"]["Me"];

function paragraphDoc(text = "Первый абзац черновика", schemaVersion = 1) {
  return {
    type: "doc",
    attrs: { schemaVersion },
    content: [
      {
        type: "paragraph",
        attrs: { blockId: "b_aaaaaaaa01" },
        content: [{ type: "text", text }],
      },
    ],
  };
}

function versionSummary(overrides: Record<string, unknown> = {}) {
  return {
    id: "00000000-0000-4000-8000-0000000000a1",
    number: 2,
    reason: "manual",
    authorKind: "human",
    comment: null,
    committedBy: { membershipId: "m-1", fullName: "Иван Тестов" },
    createdAt: "2026-12-15T10:00:00Z",
    hash: "h1",
    ...overrides,
  };
}

function panelResponse(overrides: Record<string, unknown> = {}) {
  return {
    articleId,
    state: "draft",
    currentAction: "write",
    assignee: { membershipId: "m-1", fullName: "Иван Тестов" },
    buttons: [{ action: "submit", label: "Отправить на проверку", enabled: true }],
    blockers: [],
    ...overrides,
  };
}

function defaultAuthorMe(overrides: Partial<Me> = {}): Me {
  return {
    id: "00000000-0000-4000-8000-000000000901",
    username: "author",
    memberships: [
      {
        id: "00000000-0000-4000-8000-000000000902",
        office: { id: "office-1", name: "Тестовая редакция" },
        role: "author",
        active: true,
      },
    ],
    ...overrides,
  };
}

function defaultEditorMe(): Me {
  return {
    id: "00000000-0000-4000-8000-000000000911",
    username: "editor",
    memberships: [
      {
        id: "00000000-0000-4000-8000-000000000912",
        office: { id: "office-1", name: "Тестовая редакция" },
        role: "editor",
        active: true,
      },
    ],
  };
}

function sampleFinding(
  overrides: Partial<Finding> & Pick<Finding, "id" | "title">,
): Finding {
  const text = "Первый абзац черновика";
  return {
    type: "typography",
    severity: "mandatory",
    status: "open",
    explanation: "Тестовое замечание",
    autoFix: false,
    anchors: [
      {
        versionId,
        blockId: "b_aaaaaaaa01",
        start: 7,
        end: 13,
        quote: text.slice(7, 13),
        prefix: text.slice(0, 7),
        suffix: text.slice(13),
        status: "exact",
      },
    ],
    ...overrides,
  };
}

function checkRun(
  overrides: Partial<CheckRun> & Pick<CheckRun, "id" | "checkType" | "status">,
): CheckRun {
  return {
    article: articleId,
    version: versionSummary() as components["schemas"]["TextVersionSummary"],
    scope: "full",
    selfCheck: false,
    initiator: { membershipId: "m-1", fullName: "Анна Автор" },
    startedAt: "2026-12-15T10:00:00Z",
    finishedAt: null,
    ...overrides,
  };
}

type Track2HttpStore = {
  articleState?: components["schemas"]["ArticleState"];
  canEdit: boolean;
  draft: { revision: number; doc: unknown; dirty: boolean };
  panel: unknown;
  me: Me;
  findings: Finding[];
  runs: CheckRun[];
  versions: ReturnType<typeof versionSummary>[];
  discussions: Map<string, Discussion[]>;
  media: components["schemas"]["Media"][];
  runPosts: RunRequest[];
  findingsLoads: number;
  applyCommitReanchor: boolean;
};

function createStore(partial: Partial<Track2HttpStore> = {}): Track2HttpStore {
  return {
    canEdit: true,
    draft: { revision: 3, doc: paragraphDoc(), dirty: false },
    panel: panelResponse(),
    me: defaultAuthorMe(),
    findings: [],
    runs: [],
    versions: [versionSummary()],
    discussions: new Map(),
    media: [],
    runPosts: [],
    findingsLoads: 0,
    applyCommitReanchor: false,
    ...partial,
  };
}

function postCommitFindings(): Finding[] {
  const text = "Первый абзац черновика";
  return [
    sampleFinding({
      id: findingId2,
      title: "После коммита: перепривязка",
      anchors: [
        {
          versionId,
          blockId: "b_aaaaaaaa01",
          start: 7,
          end: 13,
          quote: text.slice(7, 13),
          status: "relocated",
        },
      ],
    }),
    sampleFinding({
      id: findingId3,
      title: "Нужна перепроверка",
      needsRecheck: true,
    }),
    sampleFinding({
      id: findingId4,
      title: "Устаревшее автозамечание",
      status: "outdated",
      anchors: [],
      placeNotFound: true,
    }),
  ];
}

function installFetchMock(store: Track2HttpStore) {
  const fetchMock = vi.fn(async (input: Request) => {
    const path = new URL(input.url).pathname;

    if (path === `/api/v1/articles/${articleId}`) {
      const authorMembershipId =
        store.me.memberships.find((m) => m.office.id === "office-1" && m.active !== false)?.id ??
        "00000000-0000-4000-8000-000000000902";
      return jsonResponse(200, {
        id: articleId,
        title: "Материал для проверки",
        office: { id: "office-1", name: "Тестовая редакция" },
        state: store.articleState ?? "draft",
        author: { membershipId: authorMembershipId, fullName: "Иван Тестов" },
        source: "paste",
        workingDraftDirty: store.draft.dirty,
        canEdit: store.canEdit,
      });
    }
    if (path === `/api/v1/articles/${articleId}/draft`) {
      if (input.method === "PUT") {
        const requestBody = (await input.clone().json()) as { doc: unknown };
        store.draft = {
          revision: store.draft.revision + 1,
          doc: requestBody.doc,
          dirty: true,
        };
        return jsonResponse(200, {
          articleId,
          revision: store.draft.revision,
          doc: store.draft.doc,
          dirty: true,
          savedAt: "2026-12-15T12:34:56Z",
        });
      }
      return jsonResponse(200, {
        articleId,
        revision: store.draft.revision,
        doc: store.draft.doc,
        dirty: store.draft.dirty,
      });
    }
    if (path === `/api/v1/articles/${articleId}/panel`) {
      return jsonResponse(200, store.panel);
    }
    if (path === findingsPath && input.method === "GET") {
      store.findingsLoads += 1;
      return jsonResponse(200, store.findings);
    }
    if (path === findingsPath && input.method === "POST") {
      const body = (await input.clone().json()) as components["schemas"]["FindingCreate"];
      const created: Finding = {
        id: findingId5,
        type: body.type,
        severity: body.severity ?? "advisory",
        status: "open",
        title: body.title,
        explanation: body.explanation,
        autoFix: false,
        anchors: (body.anchors ?? []) as Finding["anchors"],
      };
      store.findings.push(created);
      return jsonResponse(201, created);
    }
    if (path === "/api/v1/me") {
      return jsonResponse(200, store.me);
    }
    if (path === runsPath && input.method === "GET") {
      return jsonResponse(200, store.runs);
    }
    if (path === runsPath && input.method === "POST") {
      const body = (await input.clone().json()) as RunRequest;
      store.runPosts.push(body);
      const created = body.types.map((checkType, index) =>
        checkRun({
          id: `run-${checkType}-${store.runs.length + index}`,
          checkType,
          status: "queued",
          scope: body.scope ?? "full",
          selfCheck: body.selfCheck ?? false,
        }),
      );
      store.runs.unshift(...created);
      return jsonResponse(202, created);
    }
    if (path === mediaPath) {
      return jsonResponse(200, store.media);
    }
    if (path === `/api/v1/articles/${articleId}/versions` && input.method === "GET") {
      return jsonResponse(200, store.versions);
    }
    if (path === `/api/v1/articles/${articleId}/versions` && input.method === "POST") {
      const body = (await input.clone().json()) as { comment?: string };
      const created = versionSummary({
        id: "00000000-0000-4000-8000-0000000000a3",
        number: 3,
        comment: body.comment ?? null,
      });
      store.versions.unshift(created);
      if (store.applyCommitReanchor) {
        store.findings = postCommitFindings();
        store.runs.unshift(
          checkRun({
            id: "run-typography-outdated",
            checkType: "typography",
            status: "outdated",
            version: versionSummary({ number: 2 }) as components["schemas"]["TextVersionSummary"],
          }),
        );
      }
      return jsonResponse(201, created);
    }
    if (path.startsWith("/api/v1/versions/")) {
      return jsonResponse(200, { ...versionSummary(), doc: paragraphDoc("Текст версии") });
    }
    const decisionMatch = path.match(/^\/api\/v1\/findings\/([^/]+)\/decision$/);
    if (decisionMatch && input.method === "POST") {
      const id = decisionMatch[1]!;
      const body = (await input.clone().json()) as components["schemas"]["FindingDecision"];
      const finding = store.findings.find((item) => item.id === id);
      if (!finding) return jsonResponse(404, { title: "Не найдено", status: 404 });
      const nextStatus =
        body.decision === "accept"
          ? "accepted"
          : body.decision === "reject"
            ? "rejected"
            : "withdrawn";
      const updated: Finding = {
        ...finding,
        status: nextStatus,
        decidedBy: { membershipId: "m-1", fullName: "Тест" },
        decidedAt: "2026-12-15T11:00:00Z",
      };
      store.findings = store.findings.map((item) => (item.id === id ? updated : item));
      return jsonResponse(200, updated);
    }
    if (path === "/api/v1/findings/decisions" && input.method === "POST") {
      const body = (await input.clone().json()) as {
        findingIds: string[];
        decision: components["schemas"]["FindingDecision"];
      };
      const nextStatus =
        body.decision.decision === "accept"
          ? "accepted"
          : body.decision.decision === "reject"
            ? "rejected"
            : "withdrawn";
      store.findings = store.findings.map((finding) =>
        body.findingIds.includes(finding.id)
          ? {
              ...finding,
              status: nextStatus,
              decidedBy: { membershipId: "m-1", fullName: "Тест" },
              decidedAt: "2026-12-15T11:00:00Z",
            }
          : finding,
      );
      return jsonResponse(200, []);
    }
    const discussionMatch = path.match(/^\/api\/v1\/findings\/([^/]+)\/discussion$/);
    if (discussionMatch) {
      const findingId = discussionMatch[1]!;
      if (input.method === "GET") {
        return jsonResponse(200, store.discussions.get(findingId) ?? []);
      }
      if (input.method === "POST") {
        const body = (await input.clone().json()) as { text: string; parent?: string };
        const message: Discussion = {
          id: body.parent ? discussionReplyId : discussionRootId,
          author: defaultAuthorMe().memberships[0]
            ? {
                membershipId: defaultAuthorMe().memberships[0]!.id,
                fullName: "Автор Тест",
              }
            : { membershipId: "m-1", fullName: "Автор Тест" },
          text: body.text,
          parent: body.parent,
          at: "2026-12-15T12:00:00Z",
        };
        const thread = store.discussions.get(findingId) ?? [];
        thread.push(message);
        store.discussions.set(findingId, thread);
        return jsonResponse(201, message);
      }
    }
    return jsonResponse(404, { title: "Не найдено", status: 404 });
  });
  vi.stubGlobal("fetch", fetchMock);
  return fetchMock;
}

function renderTrack2Page(store: Track2HttpStore) {
  installFetchMock(store);
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const view = render(
    <MantineProvider>
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={[{ pathname: `/articles/${articleId}` }]}>
          <Routes>
            <Route path="/articles/:id" element={<ArticlePage />} />
          </Routes>
        </MemoryRouter>
      </QueryClientProvider>
    </MantineProvider>,
  );
  return { ...view, queryClient };
}

function lastUpdateHandler(onSpy: ReturnType<typeof vi.spyOn>): () => void {
  const index = onSpy.mock.calls.findLastIndex(
    ([name]: [unknown, ...unknown[]]) => name === "update",
  );
  expect(index).toBeGreaterThanOrEqual(0);
  return onSpy.mock.calls[index]![1] as () => void;
}

async function readyEditor(onSpy: ReturnType<typeof vi.spyOn>) {
  expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
  act(() => lastUpdateHandler(onSpy)());
}

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("Track 2 acceptance", () => {
  describe("track2FullWorkflow", () => {
    it("loads the workspace, toggles Work/Read, and runs checks with passport updates", async () => {
      const store = createStore({
        findings: [
          sampleFinding({
            id: findingId1,
            title: "Проверить слово «абзац»",
          }),
        ],
      });
      renderTrack2Page(store);

      expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();
      expect(screen.getByRole("radio", { name: "Работа" })).toBeChecked();
      expect(await screen.findByText("Проверить слово «абзац»")).toBeInTheDocument();
      await waitFor(() => {
        expect(document.querySelectorAll(".finding").length).toBeGreaterThan(0);
      });

      fireEvent.click(screen.getByRole("radio", { name: "Чтение" }));
      expect(screen.queryByText("Проверить слово «абзац»")).not.toBeInTheDocument();
      await waitFor(() => {
        expect(document.querySelectorAll(".finding")).toHaveLength(0);
      });

      fireEvent.click(screen.getByRole("radio", { name: "Работа" }));
      expect(await screen.findByText("Проверить слово «абзац»")).toBeInTheDocument();

      fireEvent.click(screen.getByRole("tab", { name: "Проверки" }));
      expect(await screen.findByText("Запуск проверок")).toBeInTheDocument();
      fireEvent.click(screen.getByRole("button", { name: "Запустить проверки" }));

      expect(await screen.findByText("Проверки поставлены в очередь")).toBeInTheDocument();
      await waitFor(() => {
        expect(store.runPosts[0]).toEqual({
          types: ["typography", "glossary", "style"],
          scope: "full",
        });
      });
      expect(await screen.findAllByText("В очереди")).not.toHaveLength(0);

      fireEvent.click(screen.getByRole("radio", { name: "Изменённые блоки" }));
      fireEvent.click(screen.getByRole("checkbox", { name: "Глоссарий" }));
      fireEvent.click(screen.getByRole("switch", { name: "Самопроверка" }));
      fireEvent.click(screen.getByRole("button", { name: "Запустить проверки" }));

      await waitFor(() => {
        expect(store.runPosts[1]).toEqual({
          types: ["typography", "style"],
          scope: "changed_blocks",
          selfCheck: true,
        });
      });
      expect((await screen.findAllByText("Изменённые блоки")).length).toBeGreaterThan(0);
    });
  });

  describe("track2AutoFixAndDecisions", () => {
    it("applies exact auto-fix and posts accept", async () => {
      const onSpy = vi.spyOn(Editor.prototype, "on");
      const store = createStore({
        findings: [
          sampleFinding({
            id: findingId1,
            title: "Автоправка exact",
            autoFix: true,
            suggestion: { replace: "параграф" },
          }),
        ],
      });
      renderTrack2Page(store);
      await readyEditor(onSpy);

      fireEvent.click(screen.getByTestId("finding-autofix-apply"));
      await waitFor(() => {
        expect(screen.getByText(/параграф/)).toBeInTheDocument();
        expect(store.findings[0]?.status).toBe("accepted");
      });
    });

    it("requires confirmation for relocated auto-fix then accepts", async () => {
      const onSpy = vi.spyOn(Editor.prototype, "on");
      const text = "Первый абзац черновика";
      const store = createStore({
        findings: [
          sampleFinding({
            id: findingId2,
            title: "Автоправка relocated",
            autoFix: true,
            suggestion: { replace: "лист" },
            anchors: [
              {
                versionId,
                blockId: "b_aaaaaaaa01",
                start: 13,
                end: 22,
                quote: text.slice(13, 22),
                status: "relocated",
              },
            ],
          }),
        ],
      });
      renderTrack2Page(store);
      await readyEditor(onSpy);

      fireEvent.click(screen.getByTestId("finding-autofix-apply"));
      expect(screen.getByTestId("finding-autofix-confirm")).toBeInTheDocument();
      fireEvent.click(screen.getByTestId("finding-autofix-confirm"));

      await waitFor(() => {
        expect(store.findings[0]?.status).toBe("accepted");
      });
    });

    it("rejects with remember as editor", async () => {
      const store = createStore({
        me: defaultEditorMe(),
        findings: [
          sampleFinding({
            id: findingId1,
            title: "Отклонить с запоминанием",
          }),
        ],
      });
      renderTrack2Page(store);
      expect(await screen.findByText("Отклонить с запоминанием")).toBeInTheDocument();

      fireEvent.click(screen.getByTestId("finding-decision-remember"));
      fireEvent.click(screen.getByTestId("finding-decision-reject"));

      await waitFor(() => {
        expect(store.findings[0]?.status).toBe("rejected");
      });
    });

    it("shows remember for article author in draft", async () => {
      const store = createStore({
        findings: [
          sampleFinding({
            id: findingId1,
            title: "Запомнить автором",
          }),
        ],
      });
      renderTrack2Page(store);
      expect(await screen.findByText("Запомнить автором")).toBeInTheDocument();
      expect(screen.getByTestId("finding-decision-remember")).toBeInTheDocument();
      expect(screen.getByTestId("finding-decision-remember-article-hint")).toHaveTextContent(
        "Только для этого материала",
      );
    });

    it("hides remember when article is in review", async () => {
      const store = createStore({
        articleState: "review",
        findings: [
          sampleFinding({
            id: findingId1,
            title: "Без запоминания в ревью",
          }),
        ],
      });
      renderTrack2Page(store);
      expect(await screen.findByText("Без запоминания в ревью")).toBeInTheDocument();
      expect(screen.queryByTestId("finding-decision-remember")).not.toBeInTheDocument();
    });

    it("batch-accepts selected open findings", async () => {
      const store = createStore({
        findings: [
          sampleFinding({ id: findingId1, title: "Пакет 1" }),
          sampleFinding({ id: findingId2, title: "Пакет 2" }),
        ],
      });
      renderTrack2Page(store);
      expect(await screen.findByText("Пакет 1")).toBeInTheDocument();

      const checkboxes = screen.getAllByRole("checkbox", {
        name: "Выбрать для пакетного решения",
      });
      fireEvent.click(checkboxes[0]!);
      fireEvent.click(checkboxes[1]!);
      fireEvent.click(screen.getByTestId("findings-batch-accept"));

      await waitFor(() => {
        expect(store.findings.every((f) => f.status === "accepted")).toBe(true);
      });
    });

    it("batch-applies auto-fix and posts batch accept", async () => {
      const onSpy = vi.spyOn(Editor.prototype, "on");
      const text = "Первый абзац черновика";
      const store = createStore({
        findings: [
          sampleFinding({
            id: findingId1,
            title: "Пакетная 1",
            autoFix: true,
            suggestion: { replace: "параграф" },
          }),
          sampleFinding({
            id: findingId2,
            title: "Пакетная 2",
            autoFix: true,
            suggestion: { replace: "лист" },
            anchors: [
              {
                versionId,
                blockId: "b_aaaaaaaa01",
                start: 13,
                end: 22,
                quote: text.slice(13, 22),
                status: "exact",
              },
            ],
          }),
        ],
      });
      renderTrack2Page(store);
      await readyEditor(onSpy);

      fireEvent.click(await screen.findByTestId("findings-autofix-batch"));

      await waitFor(() => {
        expect(store.findings.filter((f) => f.status === "accepted").length).toBe(2);
      });
    });
  });

  describe("track2ManualFindingAndDiscussion", () => {
    it("creates a document-level finding and posts discussion messages", async () => {
      const store = createStore({ findings: [] });
      renderTrack2Page(store);
      expect(await screen.findByText("Первый абзац черновика")).toBeInTheDocument();

      fireEvent.click(screen.getByTestId("create-finding-open"));
      expect(await screen.findByRole("dialog", { name: "Добавить замечание" })).toBeInTheDocument();
      expect(screen.getByText("На весь документ")).toBeInTheDocument();
      fireEvent.change(screen.getByTestId("create-finding-title"), {
        target: { value: "Ручное замечание" },
      });
      fireEvent.click(screen.getByTestId("create-finding-submit"));

      expect(await screen.findByText("Ручное замечание")).toBeInTheDocument();

      fireEvent.click(screen.getByTestId("discussion-toggle"));
      await waitFor(() => expect(screen.getByPlaceholderText("Сообщение")).toBeInTheDocument());

      fireEvent.change(screen.getByPlaceholderText("Сообщение"), {
        target: { value: "Корневой комментарий" },
      });
      fireEvent.click(screen.getByTestId("discussion-send"));

      await waitFor(() => {
        expect(store.discussions.get(findingId5)?.length ?? 0).toBeGreaterThanOrEqual(1);
      });

      await waitFor(() =>
        expect(screen.getByTestId(`discussion-message-${discussionRootId}`)).toBeInTheDocument(),
      );

      fireEvent.click(screen.getByTestId(`discussion-reply-${discussionRootId}`));
      fireEvent.change(screen.getByPlaceholderText("Сообщение"), {
        target: { value: "Ответное сообщение" },
      });
      fireEvent.click(screen.getByTestId("discussion-send"));

      await waitFor(() => {
        expect(screen.getByTestId(`discussion-message-${discussionReplyId}`)).toBeInTheDocument();
      });
      expect(screen.getByText("В ответ на Автор Тест")).toBeInTheDocument();
    });
  });

  describe("track2CommitVersionAndReanchor", () => {
    it("refetches findings after commit and shows reanchor notes", async () => {
      vi.useFakeTimers({ shouldAdvanceTime: true });
      const onSpy = vi.spyOn(Editor.prototype, "on");
      const store = createStore({
        applyCommitReanchor: true,
        findings: [
          sampleFinding({
            id: findingId1,
            title: "До коммита",
          }),
        ],
      });
      renderTrack2Page(store);
      await readyEditor(onSpy);
      const loadsBeforeCommit = store.findingsLoads;

      fireEvent.click(screen.getByRole("button", { name: "Зафиксировать версию" }));
      const dialog = await screen.findByRole("dialog", { name: "Зафиксировать версию" });
      fireEvent.click(within(dialog).getByRole("button", { name: "Зафиксировать" }));

      await screen.findByText("Версия 3 зафиксирована");
      await waitFor(() => {
        expect(store.findingsLoads).toBeGreaterThan(loadsBeforeCommit);
        expect(store.findings.length).toBeGreaterThanOrEqual(2);
      });

      expect(await screen.findByText("После коммита: перепривязка")).toBeInTheDocument();
      expect(screen.getByText("Якорь перепривязан")).toBeInTheDocument();
      expect(screen.getByText("Требует перепроверки")).toBeInTheDocument();

      fireEvent.click(screen.getByRole("switch", { name: "Показать все статусы" }));
      expect(await screen.findByText("Устаревшее автозамечание")).toBeInTheDocument();
    });
  });

  describe("track2ReadOnlyMode", () => {
    it("hides auto-fix but allows manual finding and discussion", async () => {
      const store = createStore({
        canEdit: false,
        findings: [
          sampleFinding({
            id: findingId1,
            title: "Только просмотр",
            autoFix: true,
            suggestion: { replace: "параграф" },
          }),
        ],
      });
      renderTrack2Page(store);

      expect(await screen.findByText("Только просмотр")).toBeInTheDocument();
      expect(screen.queryByTestId("finding-autofix-apply")).not.toBeInTheDocument();
      expect(screen.queryByTestId("findings-autofix-batch")).not.toBeInTheDocument();

      fireEvent.click(screen.getByTestId("create-finding-open"));
      expect(await screen.findByRole("dialog", { name: "Добавить замечание" })).toBeInTheDocument();
      fireEvent.change(screen.getByTestId("create-finding-title"), {
        target: { value: "Ручное в readonly" },
      });
      fireEvent.click(screen.getByTestId("create-finding-submit"));
      expect(await screen.findByText("Ручное в readonly")).toBeInTheDocument();

      fireEvent.click(screen.getAllByTestId("discussion-toggle")[0]!);
      await waitFor(() => expect(screen.getByPlaceholderText("Сообщение")).toBeInTheDocument());
      fireEvent.change(screen.getByPlaceholderText("Сообщение"), {
        target: { value: "Сообщение автора" },
      });
      fireEvent.click(screen.getByTestId("discussion-send"));
      await waitFor(() => {
        expect(store.discussions.get(findingId1)?.length ?? 0).toBe(1);
      });
    });
  });
});