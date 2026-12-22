// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Box, Button, Group, Loader, Stack, Text, Textarea } from "@mantine/core";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import type { Editor } from "@tiptap/core";
import { useEffect, useRef, useState, type ReactNode } from "react";

import { queryKeys } from "../api/queryKeys";
import { ApiError } from "../api/problem";
import {
  CHAT_MESSAGE_MAX_CHARS,
  cancelChat,
  chatMutationErrorMessage,
  listChat,
  postChat,
  type ChatMessage,
  type ChatMessageCreate,
} from "./chatApi";
import { ChatProposalBlock } from "./ChatProposalBlock";
import { useChatRuntime } from "./chatStore";
import {
  truncateWriterQuote,
  WRITER_REWRITE_PREFILL,
  WRITER_STRENGTHEN_PREFILL,
  type WriterAttachedSelection,
} from "./writerSelection";

// Requests already sent; survives StrictMode remounts (refs would reset), keyed by object identity.
const handledOutboundRequests = new WeakSet<ChatOutboundRequest>();

export type ChatOutboundRequest = {
  key: number;
  body: ChatMessageCreate;
  onSuccess?: () => void;
  onError?: (message: string) => void;
};

export type ChatPanelProps = {
  articleId: string;
  editor?: Editor | null;
  /** When false, hides composer (workspace read-only). Assignment chat omits this prop. */
  canCompose?: boolean;
  canDecideProposals?: boolean;
  attachedSelection?: WriterAttachedSelection | null;
  onClearAttachedSelection?: () => void;
  outboundRequest?: ChatOutboundRequest | null;
  onOutboundRequestConsumed?: () => void;
  onGeneratingChange?: (generating: boolean) => void;
};

function hasAgentReplyAfter(messages: ChatMessage[] | undefined, humanId: string): boolean {
  if (!messages) {
    return false;
  }
  const index = messages.findIndex((m) => m.id === humanId);
  if (index === -1) {
    return false;
  }
  return messages.slice(index + 1).some((m) => m.authorKind === "agent");
}

function lastMessageIndicatesGenerating(messages: ChatMessage[] | undefined): boolean {
  if (!messages?.length) {
    return false;
  }
  return messages[messages.length - 1]!.authorKind === "human";
}

export function ChatPanel({
  articleId,
  editor = null,
  canCompose = true,
  canDecideProposals = true,
  attachedSelection = null,
  onClearAttachedSelection,
  outboundRequest = null,
  onOutboundRequestConsumed,
  onGeneratingChange,
}: ChatPanelProps) {
  const queryClient = useQueryClient();
  const sentinelRef = useRef<HTMLDivElement>(null);
  const composerRef = useRef<HTMLTextAreaElement>(null);
  const [composerText, setComposerText] = useState("");
  const [awaitingReplyTo, setAwaitingReplyTo] = useState<string | null>(null);
  const [clientError, setClientError] = useState<string | null>(null);
  const [mutationError, setMutationError] = useState<string | null>(null);

  const chatQuery = useQuery({
    queryKey: queryKeys.chatAll(articleId),
    queryFn: () => listChat(articleId),
  });

  const messages = chatQuery.data;
  const historyLoaded = chatQuery.isSuccess;
  const awaitingReply =
    awaitingReplyTo !== null &&
    (!historyLoaded || !hasAgentReplyAfter(messages, awaitingReplyTo));
  const generating =
    awaitingReply || (historyLoaded && lastMessageIndicatesGenerating(messages));
  const { stream, streamText } = useChatRuntime(articleId);

  const streamMessageInHistory =
    stream !== null && messages?.some((m) => m.id === stream.chatMessageId);
  const showStreamingBubble = generating && !streamMessageInHistory;

  useEffect(() => {
    onGeneratingChange?.(generating || false);
  }, [generating, onGeneratingChange]);

  useEffect(() => {
    sentinelRef.current?.scrollIntoView?.({ block: "end" });
  }, [messages, streamText, generating]);

  const postMutation = useMutation({
    mutationFn: (body: ChatMessageCreate) => postChat(articleId, body),
    onSuccess: (humanMessage, body) => {
      setAwaitingReplyTo(humanMessage.id);
      setComposerText("");
      setClientError(null);
      setMutationError(null);
      if (body.blockRefs?.length && onClearAttachedSelection) {
        onClearAttachedSelection();
      }
      queryClient.setQueryData<ChatMessage[]>(queryKeys.chatAll(articleId), (current) => {
        const list = current ?? [];
        if (list.some((m) => m.id === humanMessage.id)) {
          return list;
        }
        return [...list, humanMessage];
      });
    },
    onError: (error) => {
      setAwaitingReplyTo(null);
      setMutationError(chatMutationErrorMessage("post", error));
    },
  });

  const cancelMutation = useMutation({
    mutationFn: () => cancelChat(articleId),
    onSuccess: () => {
      setMutationError(null);
      void queryClient.invalidateQueries({ queryKey: queryKeys.chatAll(articleId) });
    },
    onError: (error) => {
      if (error instanceof ApiError && error.status === 409) {
        setAwaitingReplyTo(null);
        void queryClient.invalidateQueries({ queryKey: queryKeys.chatAll(articleId) });
      }
      setMutationError(chatMutationErrorMessage("cancel", error));
    },
  });

  useEffect(() => {
    if (!outboundRequest) {
      return;
    }
    // Claim the request object before sending so a StrictMode effect re-run cannot post it twice.
    if (handledOutboundRequests.has(outboundRequest)) {
      return;
    }
    handledOutboundRequests.add(outboundRequest);
    const request = outboundRequest;
    postMutation.mutate(request.body, {
      onSuccess: () => {
        request.onSuccess?.();
        onOutboundRequestConsumed?.();
      },
      onError: (error) => {
        const message = chatMutationErrorMessage("post", error);
        request.onError?.(message);
        setMutationError(message);
        onOutboundRequestConsumed?.();
      },
    });
  }, [outboundRequest, onOutboundRequestConsumed, postMutation]);

  function trySend(): void {
    setClientError(null);
    setMutationError(null);
    const trimmed = composerText.trim();
    if (!trimmed) {
      return;
    }
    if (trimmed.length > CHAT_MESSAGE_MAX_CHARS) {
      setClientError(
        `Сообщение слишком длинное (не более ${CHAT_MESSAGE_MAX_CHARS} символов)`,
      );
      return;
    }
    const body: ChatMessageCreate = { text: trimmed };
    if (attachedSelection?.blockRefs.length) {
      body.blockRefs = attachedSelection.blockRefs;
    }
    postMutation.mutate(body);
  }

  const displayError = clientError ?? mutationError;
  const composerDisabled = generating || postMutation.isPending;
  const showComposerChrome = editor != null;
  const showComposer = canCompose;

  const emptyHistory =
    historyLoaded && (messages?.length ?? 0) === 0 && !showStreamingBubble;

  const focusComposer = () => {
    composerRef.current?.focus();
  };

  return (
    <Stack gap="sm" data-testid="writer-chat-panel">
      {chatQuery.isPending && <CenteredLoader />}
      {chatQuery.isError && (
        <Alert color="red" title="Не удалось загрузить чат">
          <Button
            variant="light"
            size="xs"
            mt="xs"
            onClick={() => void chatQuery.refetch()}
          >
            Повторить
          </Button>
        </Alert>
      )}
      {chatQuery.isSuccess && (
        <Stack gap="xs">
          {emptyHistory && (
            <Text size="sm" c="dimmed" data-testid="writer-chat-empty">
              Сообщений пока нет
            </Text>
          )}
          {messages?.map((message) => {
            if (stream && message.id === stream.chatMessageId && showStreamingBubble) {
              return null;
            }
            return (
              <ChatMessageBubble
                key={message.id}
                message={message}
                articleId={articleId}
                editor={editor}
                canDecide={canDecideProposals}
              />
            );
          })}
          {showStreamingBubble && (
            <Box data-testid="writer-chat-streaming">
              <AgentBubble>
                {streamText ? (
                  <Text size="sm" component="span" style={{ whiteSpace: "pre-wrap" }}>
                    {streamText}
                    <span className="writer-chat-cursor">▋</span>
                  </Text>
                ) : (
                  <Text size="sm" c="dimmed">
                    Агент отвечает…
                  </Text>
                )}
              </AgentBubble>
            </Box>
          )}
          <div ref={sentinelRef} />
        </Stack>
      )}
      {displayError && (
        <Alert color="red" data-testid="writer-chat-error">
          {displayError}
        </Alert>
      )}
      {showComposer && showComposerChrome && attachedSelection ? (
        <Stack gap="xs">
          <Group gap="xs" wrap="wrap">
            <Text size="sm" data-testid="writer-chat-fragment-chip">
              Фрагмент: {truncateWriterQuote(attachedSelection.quote)}
              {onClearAttachedSelection ? (
                <Button
                  variant="subtle"
                  size="compact-xs"
                  ml="xs"
                  aria-label="Снять фрагмент"
                  onClick={onClearAttachedSelection}
                >
                  ×
                </Button>
              ) : null}
            </Text>
          </Group>
          <Group gap="xs">
            <Button
              size="xs"
              variant="light"
              data-testid="writer-chat-rewrite"
              disabled={composerDisabled}
              onClick={() => {
                setComposerText((current) => {
                  const trimmed = current.trim();
                  if (trimmed === "" || trimmed === WRITER_STRENGTHEN_PREFILL) {
                    return WRITER_REWRITE_PREFILL;
                  }
                  return current;
                });
                focusComposer();
              }}
            >
              Переписать
            </Button>
            <Button
              size="xs"
              variant="light"
              data-testid="writer-chat-strengthen"
              disabled={composerDisabled}
              onClick={() => {
                setComposerText((current) => {
                  const trimmed = current.trim();
                  if (trimmed === "" || trimmed === WRITER_REWRITE_PREFILL) {
                    return WRITER_STRENGTHEN_PREFILL;
                  }
                  return current;
                });
                focusComposer();
              }}
            >
              Усилить
            </Button>
          </Group>
        </Stack>
      ) : null}
      {showComposer ? (
        <Group align="flex-end" wrap="nowrap">
          <Textarea
            ref={composerRef}
            data-testid="writer-chat-composer"
            placeholder="Сообщение агенту"
            value={composerText}
            onChange={(e) => setComposerText(e.currentTarget.value)}
            disabled={composerDisabled}
            autosize
            minRows={2}
            style={{ flex: 1 }}
            onKeyDown={(e) => {
              if (e.key === "Enter" && (e.ctrlKey || e.metaKey)) {
                e.preventDefault();
                if (!composerDisabled && composerText.trim()) {
                  trySend();
                }
              }
            }}
          />
          <Stack gap="xs">
            {generating && (
              <Button
                data-testid="writer-chat-stop"
                variant="default"
                loading={cancelMutation.isPending}
                onClick={() => cancelMutation.mutate()}
              >
                Остановить
              </Button>
            )}
            <Button
              data-testid="writer-chat-send"
              loading={postMutation.isPending}
              disabled={composerDisabled}
              onClick={trySend}
            >
              Отправить
            </Button>
          </Stack>
        </Group>
      ) : null}
    </Stack>
  );
}

function CenteredLoader() {
  return (
    <Group justify="center" py="md">
      <Loader size="sm" />
    </Group>
  );
}

function AgentBubble({ children }: { children: ReactNode }) {
  return (
    <Group justify="flex-start">
      <Stack gap={4} maw="85%">
        <Text size="xs" c="dimmed">
          Агент
        </Text>
        <Box
          p="sm"
          style={{
            borderRadius: 8,
            background: "var(--mantine-color-gray-1)",
          }}
        >
          {children}
        </Box>
      </Stack>
    </Group>
  );
}

function ChatMessageBubble({
  message,
  articleId,
  editor,
  canDecide,
}: {
  message: ChatMessage;
  articleId: string;
  editor: Editor | null;
  canDecide: boolean;
}) {
  const isHuman = message.authorKind === "human";
  const label = isHuman ? "Вы" : "Агент";

  return (
    <Group
      justify={isHuman ? "flex-end" : "flex-start"}
      data-testid={`writer-chat-message-${message.id}`}
    >
      <Stack gap={4} maw="85%" align={isHuman ? "flex-end" : "flex-start"}>
        <Text size="xs" c="dimmed">
          {label}
        </Text>
        <Box
          p="sm"
          style={{
            borderRadius: 8,
            background: isHuman
              ? "var(--mantine-color-blue-1)"
              : "var(--mantine-color-gray-1)",
            opacity: message.interrupted ? 0.65 : 1,
          }}
        >
          {message.interrupted && (
            <Text size="xs" c="dimmed" mb={4}>
              Ответ прерван
            </Text>
          )}
          <Text size="sm" style={{ whiteSpace: "pre-wrap" }}>
            {message.text}
          </Text>
          {message.proposedChange ? (
            <ChatProposalBlock
              articleId={articleId}
              message={message}
              editor={editor}
              canDecide={canDecide}
            />
          ) : null}
        </Box>
      </Stack>
    </Group>
  );
}