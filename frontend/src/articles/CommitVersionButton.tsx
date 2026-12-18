// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Modal, Stack, Text, Textarea } from "@mantine/core";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { ApiError, unwrap } from "../api/problem";

export function CommitVersionButton({
  articleId,
  flush,
}: {
  articleId: string;
  flush: () => Promise<boolean>;
}) {
  const queryClient = useQueryClient();
  const [opened, setOpened] = useState(false);
  const [comment, setComment] = useState("");
  const [notice, setNotice] = useState<{ color: "green" | "red"; text: string } | null>(null);

  const mutation = useMutation({
    mutationFn: async (value: string) => {
      const saved = await flush();
      if (!saved) throw new Error("Сначала сохраните черновик");
      const body = value.trim() ? { comment: value.trim() } : {};
      return unwrap(
        await apiClient.POST("/articles/{id}/versions", {
          params: { path: { id: articleId } },
          body,
        }),
      );
    },
    onSuccess: (version) => {
      setOpened(false);
      setComment("");
      setNotice({ color: "green", text: `Версия ${version.number} зафиксирована` });
      void queryClient.invalidateQueries({ queryKey: ["versions", articleId] });
      void queryClient.invalidateQueries({ queryKey: queryKeys.findingsAll(articleId) });
      void queryClient.invalidateQueries({ queryKey: queryKeys.passport(articleId) });
    },
    onError: (error: unknown) => {
      const text =
        error instanceof ApiError ? error.message : error instanceof Error ? error.message : null;
      setNotice({ color: "red", text: text || "Не удалось зафиксировать версию" });
    },
  });

  return (
    <Stack gap="xs" align="flex-end">
      <Button
        variant="light"
        onClick={() => {
          setNotice(null);
          setOpened(true);
        }}
      >
        Зафиксировать версию
      </Button>
      <Modal opened={opened} onClose={() => setOpened(false)} title="Зафиксировать версию" centered>
        <Stack gap="sm">
          <Textarea
            label="Комментарий к версии"
            value={comment}
            onChange={(event) => setComment(event.currentTarget.value)}
            minRows={2}
            autosize
          />
          <Button loading={mutation.isPending} onClick={() => mutation.mutate(comment)}>
            Зафиксировать
          </Button>
        </Stack>
      </Modal>
      {notice && (
        <Alert color={notice.color} py="xs" px="sm">
          <Text size="sm">{notice.text}</Text>
        </Alert>
      )}
    </Stack>
  );
}
