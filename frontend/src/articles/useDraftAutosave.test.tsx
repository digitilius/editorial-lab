// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { act, renderHook, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { DRAFT_AUTOSAVE_DEBOUNCE_MS, useDraftAutosave, type Draft } from "./useDraftAutosave";

const articleId = "00000000-0000-4000-8000-000000000142";
const savedAt = "2026-12-15T12:34:56Z";
type FetchMock = ReturnType<typeof vi.fn>;
type DocumentJson = Draft["doc"];

function paragraphDoc(text: string): DocumentJson {
  return {
    type: "doc",
    attrs: { schemaVersion: 1 },
    content: [
      {
        type: "paragraph",
        attrs: { blockId: "b_autosave01" },
        content: [{ type: "text", text }],
      },
    ],
  } as DocumentJson;
}

function makeDraft(revision = 1, doc = paragraphDoc("Начальный текст")): Draft {
  return { articleId, revision, doc, dirty: false };
}

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": status >= 400 ? "application/problem+json" : "application/json" },
  });
}

function draftResponse(revision: number, doc: DocumentJson): Response {
  return jsonResponse(200, { articleId, revision, doc, dirty: true, savedAt });
}

function problemResponse(status: number, code: string, detail: string): Response {
  return jsonResponse(status, { status, code, title: "Ошибка", detail });
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

function requests(fetchMock: FetchMock, method: string): Request[] {
  return fetchMock.mock.calls
    .map(([input]) => input as Request)
    .filter((request) => request.method === method);
}

async function body(request: Request): Promise<{ revision: number; doc: DocumentJson }> {
  return JSON.parse(await request.clone().text()) as { revision: number; doc: DocumentJson };
}

function setup(editable = true) {
  return renderHook(
    ({ canEdit }) => useDraftAutosave({ articleId, initialDraft: makeDraft(), editable: canEdit }),
    { initialProps: { canEdit: editable } },
  );
}

async function advance(ms: number): Promise<void> {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(ms);
  });
}

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  vi.setSystemTime(new Date("2026-12-15T12:35:00Z"));
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe("useDraftAutosave", () => {
  it("debounces and coalesces edits, sends the exact revision and saves the server time", async () => {
    const fetchMock = vi.fn(async () => draftResponse(2, paragraphDoc("Новый текст")));
    vi.stubGlobal("fetch", fetchMock);
    const { result } = setup();

    await advance(10_000);
    expect(fetchMock).not.toHaveBeenCalled();
    act(() => result.current.onChange(paragraphDoc("Первая правка")));
    await advance(1_000);
    act(() => result.current.onChange(paragraphDoc("Новый текст")));

    expect(result.current.state.status).toBe("pending");
    // A margin of 1 s keeps real time (shouldAdvanceTime) on a loaded machine from firing early;
    // without the debounce reset the first edit would already have been saved here.
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS - 1_000);
    expect(fetchMock).not.toHaveBeenCalled();
    await advance(1_000);

    expect(requests(fetchMock, "PUT")).toHaveLength(1);
    expect(await body(requests(fetchMock, "PUT")[0]!)).toEqual({
      revision: 1,
      doc: paragraphDoc("Новый текст"),
    });
    await waitFor(() => expect(result.current.state.status).toBe("saved"));
    expect(result.current.state.savedAt?.getTime()).toBe(new Date(savedAt).getTime());
    expect(result.current.editorDraft).toEqual(makeDraft());
    await advance(10_000);
    expect(requests(fetchMock, "PUT")).toHaveLength(1);
  });

  it("does not overlap requests and sends one trailing save with the newest doc and revision", async () => {
    const first = deferred<Response>();
    const fetchMock = vi
      .fn()
      .mockImplementationOnce(() => first.promise)
      .mockImplementation(async () => draftResponse(3, paragraphDoc("Последняя правка")));
    vi.stubGlobal("fetch", fetchMock);
    const { result } = setup();

    act(() => result.current.onChange(paragraphDoc("Первая правка")));
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);
    expect(result.current.state.status).toBe("saving");
    act(() => result.current.onChange(paragraphDoc("Последняя правка")));
    await advance(10_000);
    expect(requests(fetchMock, "PUT")).toHaveLength(1);

    await act(async () => first.resolve(draftResponse(2, paragraphDoc("Первая правка"))));
    expect(result.current.state.status).toBe("pending");
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);

    const puts = requests(fetchMock, "PUT");
    expect(puts).toHaveLength(2);
    expect(await body(puts[1]!)).toEqual({ revision: 2, doc: paragraphDoc("Последняя правка") });
    await waitFor(() => expect(result.current.state.status).toBe("saved"));
    await advance(10_000);
    expect(requests(fetchMock, "PUT")).toHaveLength(2);
  });

  it("enters conflict only for STALE_REVISION and suppresses later automatic saves", async () => {
    const fetchMock = vi.fn(async () => problemResponse(409, "STALE_REVISION", "Старая ревизия"));
    vi.stubGlobal("fetch", fetchMock);
    const { result } = setup();

    act(() => result.current.onChange(paragraphDoc("Локальный текст")));
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);
    await waitFor(() => expect(result.current.state.status).toBe("conflict"));
    expect(result.current.state.message).toBe("Старая ревизия");
    expect(result.current.editorDraft.doc).toEqual(paragraphDoc("Начальный текст"));

    act(() => result.current.onChange(paragraphDoc("Текст после конфликта")));
    act(() => result.current.retry());
    await advance(20_000);
    expect(requests(fetchMock, "PUT")).toHaveLength(1);
    expect(result.current.editorDraft.doc).toEqual(paragraphDoc("Начальный текст"));
  });

  it.each([
    [problemResponse(409, "CONFLICT", "Обычный конфликт"), "Обычный конфликт"],
    [problemResponse(422, "VALIDATION", "Некорректный документ"), "Некорректный документ"],
    [problemResponse(500, "CONFLICT", "Сервер недоступен"), "Сервер недоступен"],
    [new TypeError("Сеть недоступна"), "Сеть недоступна"],
  ])("exposes retry and retains the latest snapshot after %s", async (failure, message) => {
    const fetchMock = vi
      .fn()
      .mockImplementationOnce(async () => {
        if (failure instanceof Response) return failure;
        throw failure;
      })
      .mockImplementationOnce(async () => draftResponse(2, paragraphDoc("Последняя правка")));
    vi.stubGlobal("fetch", fetchMock);
    const { result } = setup();

    act(() => result.current.onChange(paragraphDoc("Первая правка")));
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);
    await waitFor(() => expect(result.current.state.status).toBe("error"));
    expect(result.current.state.message).toBe(message);
    act(() => result.current.onChange(paragraphDoc("Последняя правка")));
    await act(async () => result.current.retry());

    expect(requests(fetchMock, "PUT")).toHaveLength(2);
    expect(await body(requests(fetchMock, "PUT")[1]!)).toEqual({
      revision: 1,
      doc: paragraphDoc("Последняя правка"),
    });
    await waitFor(() => expect(result.current.state.status).toBe("saved"));
  });

  it("keeps cancel and accept reload behavior separate and remounts with server content", async () => {
    const serverDoc = paragraphDoc("Серверная версия");
    const fetchMock = vi
      .fn()
      .mockImplementationOnce(async () => problemResponse(409, "STALE_REVISION", "Старая ревизия"))
      .mockImplementationOnce(async () => jsonResponse(200, makeDraft(5, serverDoc)))
      .mockImplementationOnce(async () => draftResponse(6, paragraphDoc("После загрузки")));
    vi.stubGlobal("fetch", fetchMock);
    const confirmMock = vi.spyOn(window, "confirm").mockReturnValue(false);
    const { result } = setup();

    act(() => result.current.onChange(paragraphDoc("Локальный текст")));
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);
    await waitFor(() => expect(result.current.state.status).toBe("conflict"));
    await act(async () => result.current.reloadServer());
    expect(requests(fetchMock, "GET")).toHaveLength(0);
    expect(result.current.editorSession).toBe(0);

    confirmMock.mockReturnValue(true);
    await act(async () => result.current.reloadServer());
    expect(result.current.editorSession).toBe(1);
    expect(result.current.editorDraft.revision).toBe(5);
    expect(result.current.editorDraft.doc).toEqual(serverDoc);
    expect(result.current.state.status).toBe("idle");

    act(() => result.current.onChange(paragraphDoc("После загрузки")));
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);
    expect(await body(requests(fetchMock, "PUT")[1]!)).toMatchObject({ revision: 5 });
  });

  it("overwrites with GET then PUT and saves edits made during recovery next", async () => {
    const latest = deferred<Response>();
    const overwritten = deferred<Response>();
    const localDoc = paragraphDoc("Локальный текст");
    const duringGet = paragraphDoc("Правка во время GET");
    const duringPut = paragraphDoc("Правка во время PUT");
    const fetchMock = vi
      .fn()
      .mockImplementationOnce(async () => problemResponse(409, "STALE_REVISION", "Старая ревизия"))
      .mockImplementationOnce(() => latest.promise)
      .mockImplementationOnce(() => overwritten.promise)
      .mockImplementationOnce(async () => draftResponse(9, duringPut));
    vi.stubGlobal("fetch", fetchMock);
    const { result } = setup();

    act(() => result.current.onChange(localDoc));
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);
    await waitFor(() => expect(result.current.state.status).toBe("conflict"));
    await act(async () => {
      void result.current.overwriteLocal();
      await Promise.resolve();
    });
    expect(requests(fetchMock, "GET")).toHaveLength(1);
    expect(requests(fetchMock, "PUT")).toHaveLength(1);

    act(() => result.current.onChange(duringGet));
    await act(async () => latest.resolve(jsonResponse(200, makeDraft(7))));
    await waitFor(() => expect(requests(fetchMock, "PUT")).toHaveLength(2));
    expect(await body(requests(fetchMock, "PUT")[1]!)).toEqual({ revision: 7, doc: duringGet });
    act(() => result.current.onChange(duringPut));
    await act(async () => overwritten.resolve(draftResponse(8, duringGet)));
    expect(result.current.editorSession).toBe(0);
    expect(result.current.editorDraft).toEqual(makeDraft());

    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);
    expect(requests(fetchMock, "PUT")).toHaveLength(3);
    expect(await body(requests(fetchMock, "PUT")[2]!)).toEqual({ revision: 8, doc: duringPut });
    await waitFor(() => expect(result.current.state.status).toBe("saved"));
  });

  it("stays conflicted when overwrite receives STALE_REVISION again", async () => {
    const fetchMock = vi.fn(async (input: Request) =>
      input.method === "GET"
        ? jsonResponse(200, makeDraft(4))
        : problemResponse(409, "STALE_REVISION", "Ревизия снова устарела"),
    );
    vi.stubGlobal("fetch", fetchMock);
    const { result } = setup();

    act(() => result.current.onChange(paragraphDoc("Локальный текст")));
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);
    await waitFor(() => expect(result.current.state.status).toBe("conflict"));
    await act(async () => result.current.overwriteLocal());

    expect(result.current.state.status).toBe("conflict");
    expect(result.current.state.message).toBe("Ревизия снова устарела");
    expect(requests(fetchMock, "GET")).toHaveLength(1);
    expect(requests(fetchMock, "PUT")).toHaveLength(2);
    act(() => result.current.onChange(paragraphDoc("Новая локальная правка")));
    await advance(10_000);
    expect(requests(fetchMock, "PUT")).toHaveLength(2);
  });

  it("does not save in read-only mode and cancels pending work when editing is disabled", async () => {
    const fetchMock = vi.fn(async () => draftResponse(2, paragraphDoc("Текст")));
    vi.stubGlobal("fetch", fetchMock);
    const { result, rerender } = setup(false);

    act(() => result.current.onChange(paragraphDoc("Только чтение")));
    await advance(10_000);
    expect(fetchMock).not.toHaveBeenCalled();
    rerender({ canEdit: true });
    act(() => result.current.onChange(paragraphDoc("Текст")));
    rerender({ canEdit: false });
    await advance(10_000);
    act(() => {
      result.current.retry();
      result.current.flush();
    });
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("flushes a dirty snapshot on unmount", async () => {
    const fetchMock = vi.fn(async () => draftResponse(2, paragraphDoc("Несохранённый текст")));
    vi.stubGlobal("fetch", fetchMock);
    const { result, unmount } = setup();

    act(() => result.current.onChange(paragraphDoc("Несохранённый текст")));
    unmount();

    await waitFor(() => expect(requests(fetchMock, "PUT")).toHaveLength(1));
    expect(await body(requests(fetchMock, "PUT")[0]!)).toEqual({
      revision: 1,
      doc: paragraphDoc("Несохранённый текст"),
    });
  });

  it("does not start a concurrent or trailing PUT when unmounted during a request", async () => {
    const first = deferred<Response>();
    const fetchMock = vi.fn(() => first.promise);
    vi.stubGlobal("fetch", fetchMock);
    const { result, unmount } = setup();

    act(() => result.current.onChange(paragraphDoc("Первая правка")));
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);
    act(() => result.current.onChange(paragraphDoc("Последняя правка")));
    unmount();
    expect(requests(fetchMock, "PUT")).toHaveLength(1);

    await act(async () => first.resolve(draftResponse(2, paragraphDoc("Первая правка"))));
    await advance(20_000);
    expect(requests(fetchMock, "PUT")).toHaveLength(1);
  });

  it("flush saves pending changes and resolves true", async () => {
    const fetchMock = vi.fn(async () => draftResponse(2, paragraphDoc("К фиксации")));
    vi.stubGlobal("fetch", fetchMock);
    const { result } = setup();

    act(() => result.current.onChange(paragraphDoc("К фиксации")));
    let flushed: boolean | undefined;
    await act(async () => {
      flushed = await result.current.flush();
    });

    expect(flushed).toBe(true);
    expect(requests(fetchMock, "PUT")).toHaveLength(1);
    expect(await body(requests(fetchMock, "PUT")[0]!)).toEqual({
      revision: 1,
      doc: paragraphDoc("К фиксации"),
    });
    expect(result.current.state.status).toBe("saved");
  });

  it("flush waits for an in-flight save and saves trailing changes", async () => {
    const first = deferred<Response>();
    const fetchMock = vi
      .fn()
      .mockImplementationOnce(() => first.promise)
      .mockImplementation(async () => draftResponse(3, paragraphDoc("Хвост")));
    vi.stubGlobal("fetch", fetchMock);
    const { result } = setup();

    act(() => result.current.onChange(paragraphDoc("Первое")));
    await advance(DRAFT_AUTOSAVE_DEBOUNCE_MS);
    act(() => result.current.onChange(paragraphDoc("Хвост")));
    let flushed: boolean | undefined;
    const p = act(async () => {
      flushed = await result.current.flush();
    });
    expect(requests(fetchMock, "PUT")).toHaveLength(1);
    await act(async () => first.resolve(draftResponse(2, paragraphDoc("Первое"))));
    await p;

    expect(flushed).toBe(true);
    expect(requests(fetchMock, "PUT")).toHaveLength(2);
    expect(await body(requests(fetchMock, "PUT")[1]!)).toMatchObject({
      revision: 2,
      doc: paragraphDoc("Хвост"),
    });
  });

  it("flush resolves false on conflict and blocks when dirty", async () => {
    const fetchMock = vi.fn(async () => problemResponse(409, "STALE_REVISION", "Старая ревизия"));
    vi.stubGlobal("fetch", fetchMock);
    const { result } = setup();

    act(() => result.current.onChange(paragraphDoc("Локальный")));
    let flushed: boolean | undefined;
    await act(async () => {
      flushed = await result.current.flush();
    });

    expect(flushed).toBe(false);
    expect(result.current.state.status).toBe("conflict");
  });

  it("flush resolves true when nothing is pending", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const { result } = setup();

    let flushed: boolean | undefined;
    await act(async () => {
      flushed = await result.current.flush();
    });
    expect(flushed).toBe(true);
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
