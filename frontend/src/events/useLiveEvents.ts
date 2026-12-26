// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useQueryClient } from "@tanstack/react-query";
import { useEffect, useState } from "react";

import { queryKeys } from "../api/queryKeys";
import { applyChatDelta, applyChatMessage } from "../articles/chatStore";
import { getValidAccessToken, recoverAccessToken } from "../auth/oauth";
import {
  connectLiveEvents,
  FatalError,
  type LiveConnectionState,
  type SseEvent,
} from "./liveEvents";

export type { LiveConnectionState } from "./liveEvents";

/** Opens the live event stream once for the signed-in layout and invalidates affected queries. */
export function useLiveEvents(): LiveConnectionState {
  const queryClient = useQueryClient();
  const [state, setState] = useState<LiveConnectionState>("connecting");

  useEffect(() => {
    const controller = new AbortController();

    function onEvent(event: SseEvent): void {
      if (event.type === "action.created") {
        void queryClient.invalidateQueries({ queryKey: queryKeys.actionsAll });
        return;
      }
      if (event.type === "run.finished") {
        if (event.articleId) {
          void queryClient.invalidateQueries({ queryKey: queryKeys.passport(event.articleId) });
          void queryClient.invalidateQueries({ queryKey: queryKeys.findingsAll(event.articleId) });
        } else {
          void queryClient.invalidateQueries({ queryKey: queryKeys.findingsPrefix });
          void queryClient.invalidateQueries({ queryKey: queryKeys.passportPrefix });
        }
        return;
      }
      if (event.type === "article.changed") {
        void queryClient.invalidateQueries({ queryKey: queryKeys.actionsAll });
        void queryClient.invalidateQueries({ queryKey: queryKeys.articlesAll });
        if (event.articleId) {
          void queryClient.invalidateQueries({ queryKey: queryKeys.article(event.articleId) });
          void queryClient.invalidateQueries({ queryKey: ["draft", event.articleId] });
          void queryClient.invalidateQueries({ queryKey: ["versions", event.articleId] });
          void queryClient.invalidateQueries({ queryKey: queryKeys.findingsAll(event.articleId) });
          void queryClient.invalidateQueries({ queryKey: queryKeys.passport(event.articleId) });
          void queryClient.invalidateQueries({ queryKey: queryKeys.sourcesAll(event.articleId) });
          void queryClient.invalidateQueries({ queryKey: queryKeys.outlineAll(event.articleId) });
        }
        return;
      }
      if (event.type === "chat.delta") {
        applyChatDelta(event);
        return;
      }
      if (event.type === "chat.message") {
        applyChatMessage(event);
        if (event.articleId) {
          void queryClient.invalidateQueries({ queryKey: queryKeys.chatAll(event.articleId) });
        }
        return;
      }
      if (event.type === "dictionary.changed") {
        void queryClient.invalidateQueries({ queryKey: queryKeys.glossaryAll });
        return;
      }
    }

    function onOpen(_wasReconnect: boolean): void {
      // On the first open, events that happened between the initial list fetch and the stream
      // opening have no Last-Event-ID to replay, so refetch on every open. On reconnect, we may
      // have missed events outside the replay window.
      void queryClient.invalidateQueries({ queryKey: queryKeys.actionsAll });
      void queryClient.invalidateQueries({ queryKey: queryKeys.articlesAll });
      void queryClient.invalidateQueries({ queryKey: queryKeys.findingsPrefix });
      void queryClient.invalidateQueries({ queryKey: queryKeys.passportPrefix });
      void queryClient.invalidateQueries({ queryKey: queryKeys.sourcesPrefix });
      void queryClient.invalidateQueries({ queryKey: queryKeys.outlinePrefix });
      void queryClient.invalidateQueries({ queryKey: queryKeys.chatPrefix });
      void queryClient.invalidateQueries({ queryKey: ["draft"] });
      void queryClient.invalidateQueries({ queryKey: ["versions"] });
    }

    void connectLiveEvents({
      signal: controller.signal,
      getAccessToken: getValidAccessToken,
      recoverAccessToken,
      onEvent,
      onOpen,
      onStateChange: setState,
    }).catch((error: unknown) => {
      if (controller.signal.aborted) return;
      // The stream stopped: either the session is gone (FatalError; the auth layer starts a new
      // sign-in once the tokens are cleared) or an unexpected error ended the loop.
      if (!(error instanceof FatalError)) {
        console.error("Live events stopped", error);
      }
      setState("offline");
    });

    return () => {
      controller.abort();
    };
  }, [queryClient]);

  return state;
}
