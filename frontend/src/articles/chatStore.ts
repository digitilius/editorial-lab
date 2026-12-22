// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useSyncExternalStore } from "react";

import type { components } from "../api/schema";

type ChatMessage = components["schemas"]["ChatMessage"];

export type ChatStream = {
  chatMessageId: string;
  chunks: Map<number, string>;
  maxSeq: number;
};

type ArticleChatRuntime = {
  stream: ChatStream | null;
};

type ChatListener = () => void;

const runtimes = new Map<string, ArticleChatRuntime>();
const listeners = new Set<ChatListener>();

function defaultRuntime(): ArticleChatRuntime {
  return { stream: null };
}

function getRuntime(articleId: string): ArticleChatRuntime {
  let runtime = runtimes.get(articleId);
  if (!runtime) {
    runtime = defaultRuntime();
    runtimes.set(articleId, runtime);
  }
  return runtime;
}

function notify(): void {
  for (const listener of listeners) {
    listener();
  }
}

export function subscribe(listener: ChatListener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function getChatRuntimeSnapshot(articleId: string): ArticleChatRuntime {
  return getRuntime(articleId);
}

export function resetChatStoreForTests(): void {
  runtimes.clear();
  notify();
}

export function clearStream(articleId: string): void {
  const runtime = getRuntime(articleId);
  if (runtime.stream === null) {
    return;
  }
  // Replace the runtime object so useSyncExternalStore sees a new snapshot.
  runtimes.set(articleId, { stream: null });
  notify();
}

export function assembledStreamText(stream: ChatStream): string {
  const seqs = [...stream.chunks.keys()].sort((a, b) => a - b);
  let text = "";
  for (const seq of seqs) {
    text += stream.chunks.get(seq) ?? "";
  }
  return text;
}

type ChatDeltaEvent = {
  type?: string;
  articleId?: string;
  chatMessageId?: string;
  seq?: number;
  delta?: string;
};

export function applyChatDelta(event: ChatDeltaEvent): void {
  const articleId = event.articleId;
  const chatMessageId = event.chatMessageId;
  const seq = event.seq;
  const delta = event.delta;
  if (
    !articleId ||
    !chatMessageId ||
    typeof seq !== "number" ||
    !Number.isFinite(seq) ||
    seq < 1 ||
    typeof delta !== "string"
  ) {
    return;
  }

  const runtime = getRuntime(articleId);
  const previous = runtime.stream;
  const base =
    previous && previous.chatMessageId === chatMessageId
      ? previous
      : { chatMessageId, chunks: new Map<number, string>(), maxSeq: 0 };
  const chunks = new Map(base.chunks);
  chunks.set(seq, delta);
  // New objects on every change: useSyncExternalStore compares snapshots by reference.
  runtimes.set(articleId, {
    stream: { chatMessageId, chunks, maxSeq: Math.max(base.maxSeq, seq) },
  });
  notify();
}

type ChatMessageEvent = {
  type?: string;
  articleId?: string;
  message?: ChatMessage;
};

export function applyChatMessage(event: ChatMessageEvent): void {
  const articleId = event.articleId;
  if (!articleId || !event.message) {
    return;
  }
  clearStream(articleId);
}

export function useChatRuntime(articleId: string): {
  stream: ChatStream | null;
  streamText: string;
} {
  const snapshot = useSyncExternalStore(
    subscribe,
    () => getChatRuntimeSnapshot(articleId),
    () => getChatRuntimeSnapshot(articleId),
  );
  const stream = snapshot.stream;
  return {
    stream,
    streamText: stream ? assembledStreamText(stream) : "",
  };
}