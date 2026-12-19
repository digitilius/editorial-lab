// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Button,
  Group,
  Loader,
  Stack,
  Text,
  Textarea,
  UnstyledButton,
} from "@mantine/core";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useMemo, useState } from "react";

import { queryKeys } from "../api/queryKeys";
import { ApiError } from "../api/problem";
import { formatDecisionDate } from "./findingDecisionUtils";
import { listDiscussion, postDiscussion, type Discussion } from "./findingsApi";

export function FindingDiscussionThread({ findingId }: { findingId: string }) {
  const queryClient = useQueryClient();
  const [expanded, setExpanded] = useState(false);
  const [text, setText] = useState("");
  const [replyParentId, setReplyParentId] = useState<string | null>(null);

  const discussionQuery = useQuery({
    queryKey: queryKeys.discussion(findingId),
    queryFn: () => listDiscussion(findingId),
    enabled: expanded,
  });

  const messageById = useMemo(() => {
    const map = new Map<string, Discussion>();
    for (const message of discussionQuery.data ?? []) map.set(message.id, message);
    return map;
  }, [discussionQuery.data]);

  const postMutation = useMutation({
    mutationFn: () => {
      const trimmed = text.trim();
      return postDiscussion(findingId, {
        text: trimmed,
        ...(replyParentId ? { parent: replyParentId } : {}),
      });
    },
    onSuccess: async () => {
      setText("");
      setReplyParentId(null);
      await queryClient.invalidateQueries({ queryKey: queryKeys.discussion(findingId) });
    },
  });

  const trimmedText = text.trim();
  const canSend = trimmedText.length > 0 && !postMutation.isPending;

  const queryError =
    discussionQuery.isError && discussionQuery.error instanceof ApiError
      ? discussionQuery.error.message
      : discussionQuery.isError
        ? "Не удалось загрузить обсуждение"
        : null;

  const mutationError =
    postMutation.isError && postMutation.error instanceof ApiError
      ? postMutation.error.message
      : postMutation.isError
        ? "Не удалось отправить сообщение"
        : null;

  return (
    <Stack gap="xs">
      <UnstyledButton
        data-testid="discussion-toggle"
        onClick={() => setExpanded((value) => !value)}
        fz="sm"
        c="blue"
      >
        Обсуждение
      </UnstyledButton>

      {expanded ? (
        <Stack gap="sm">
          {discussionQuery.isPending ? <Loader size="sm" /> : null}
          {queryError ? (
            <Alert color="red" variant="light">
              {queryError}
            </Alert>
          ) : null}

          {(discussionQuery.data ?? []).map((message) => {
            const parent = message.parent ? messageById.get(message.parent) : undefined;
            const parentAuthor = parent?.author.fullName;
            return (
              <Stack
                key={message.id}
                gap={4}
                pl={message.parent ? "md" : undefined}
                data-testid={`discussion-message-${message.id}`}
              >
                <Group gap="xs" wrap="wrap">
                  <Text size="sm" fw={500}>
                    {message.author.fullName}
                  </Text>
                  <Text size="xs" c="dimmed">
                    {formatDecisionDate(message.at)}
                  </Text>
                </Group>
                {parentAuthor ? (
                  <Text size="xs" c="dimmed">
                    В ответ на {parentAuthor}
                  </Text>
                ) : null}
                <Text size="sm">{message.text}</Text>
                <Button
                  data-testid={`discussion-reply-${message.id}`}
                  size="xs"
                  variant="subtle"
                  onClick={() => setReplyParentId(message.id)}
                >
                  Ответить
                </Button>
              </Stack>
            );
          })}

          {replyParentId ? (
            <Button
              data-testid="discussion-cancel-reply"
              size="xs"
              variant="light"
              onClick={() => setReplyParentId(null)}
            >
              Отмена ответа
            </Button>
          ) : null}

          <Textarea
            value={text}
            onChange={(event) => setText(event.currentTarget.value)}
            minRows={2}
            autosize
            placeholder="Сообщение"
          />
          {mutationError ? (
            <Alert color="red" variant="light">
              {mutationError}
            </Alert>
          ) : null}
          <Button
            data-testid="discussion-send"
            size="sm"
            disabled={!canSend}
            loading={postMutation.isPending}
            onClick={() => postMutation.mutate()}
          >
            Отправить
          </Button>
        </Stack>
      ) : null}
    </Stack>
  );
}