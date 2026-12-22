// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { afterEach, describe, expect, it } from "vitest";

import {
  applyChatDelta,
  applyChatMessage,
  assembledStreamText,
  clearStream,
  getChatRuntimeSnapshot,
  resetChatStoreForTests,
} from "./chatStore";

const articleA = "article-a";
const articleB = "article-b";
const messageId = "msg-1";

afterEach(() => {
  resetChatStoreForTests();
});

describe("assembledStreamText", () => {
  it("concatenates deltas in ascending seq order", () => {
    applyChatDelta({
      articleId: articleA,
      chatMessageId: messageId,
      seq: 1,
      delta: "a",
    });
    applyChatDelta({
      articleId: articleA,
      chatMessageId: messageId,
      seq: 2,
      delta: "b",
    });
    applyChatDelta({
      articleId: articleA,
      chatMessageId: messageId,
      seq: 3,
      delta: "c",
    });
    const stream = getChatRuntimeSnapshot(articleA).stream!;
    expect(assembledStreamText(stream)).toBe("abc");
  });

  it("assembles out-of-order seq values", () => {
    applyChatDelta({ articleId: articleA, chatMessageId: messageId, seq: 1, delta: "a" });
    applyChatDelta({ articleId: articleA, chatMessageId: messageId, seq: 3, delta: "c" });
    applyChatDelta({ articleId: articleA, chatMessageId: messageId, seq: 2, delta: "b" });
    const stream = getChatRuntimeSnapshot(articleA).stream!;
    expect(assembledStreamText(stream)).toBe("abc");
  });

  it("lets duplicate seq overwrite", () => {
    applyChatDelta({ articleId: articleA, chatMessageId: messageId, seq: 1, delta: "x" });
    applyChatDelta({ articleId: articleA, chatMessageId: messageId, seq: 1, delta: "y" });
    const stream = getChatRuntimeSnapshot(articleA).stream!;
    expect(assembledStreamText(stream)).toBe("y");
  });

  it("replaces the stream buffer for a new chatMessageId", () => {
    applyChatDelta({ articleId: articleA, chatMessageId: messageId, seq: 1, delta: "old" });
    applyChatDelta({ articleId: articleA, chatMessageId: "msg-2", seq: 1, delta: "new" });
    const stream = getChatRuntimeSnapshot(articleA).stream!;
    expect(stream.chatMessageId).toBe("msg-2");
    expect(assembledStreamText(stream)).toBe("new");
  });
});

describe("applyChatMessage", () => {
  it("clears stream for the article", () => {
    applyChatDelta({ articleId: articleA, chatMessageId: messageId, seq: 1, delta: "x" });
    applyChatMessage({
      articleId: articleA,
      message: {
        id: messageId,
        authorKind: "agent",
        text: "done",
        at: "2026-01-01T00:00:00Z",
      },
    });
    expect(getChatRuntimeSnapshot(articleA).stream).toBeNull();
  });
});

describe("per-article isolation", () => {
  it("keeps stream state separate per articleId", () => {
    applyChatDelta({ articleId: articleA, chatMessageId: messageId, seq: 1, delta: "A" });
    applyChatDelta({ articleId: articleB, chatMessageId: messageId, seq: 1, delta: "B" });
    expect(assembledStreamText(getChatRuntimeSnapshot(articleA).stream!)).toBe("A");
    expect(assembledStreamText(getChatRuntimeSnapshot(articleB).stream!)).toBe("B");
    clearStream(articleA);
    expect(getChatRuntimeSnapshot(articleA).stream).toBeNull();
    expect(getChatRuntimeSnapshot(articleB).stream).not.toBeNull();
  });
});