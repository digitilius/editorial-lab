// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Badge, Button, Center, Group, Loader, Paper, Stack, Text } from "@mantine/core";
import { useQuery } from "@tanstack/react-query";
import { useState, type ReactNode } from "react";

import { apiClient } from "../api/client";
import { ApiError, unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { isBlockNodeType } from "../editor/contract";

type VersionDiff = components["schemas"]["VersionDiff"];
type DiffBlock = VersionDiff["blocks"][number];
type AuthorKind = components["schemas"]["AuthorKind"];

export interface BlockText {
  type: string;
  text: string;
}

interface JsonNode {
  type?: string;
  text?: string;
  attrs?: { blockId?: unknown; alt?: unknown; [key: string]: unknown };
  content?: unknown[];
}

function isRecord(value: unknown): value is JsonNode {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function collectText(node: unknown): string {
  if (!isRecord(node)) return "";
  if (node.type === "text") return typeof node.text === "string" ? node.text : "";
  if (node.type === "hardBreak") return "\n";
  if (!Array.isArray(node.content)) return "";
  return node.content.map(collectText).join("");
}

function directInlineText(node: JsonNode): boolean {
  if (!Array.isArray(node.content)) return false;
  return node.content.some((child) => {
    if (!isRecord(child)) return false;
    return child.type === "text" || child.type === "hardBreak";
  });
}

function textLines(node: unknown): string[] {
  if (!isRecord(node)) return [];
  if (directInlineText(node)) return [collectText(node)];
  return Array.isArray(node.content) ? node.content.flatMap(textLines) : [];
}

function figureLabel(node: JsonNode): string {
  if (!Array.isArray(node.content)) return "[рисунок]";
  const image = node.content.find((child) => isRecord(child) && child.type === "image");
  const alt =
    isRecord(image) && typeof image.attrs?.alt === "string" && image.attrs.alt.trim()
      ? image.attrs.alt.trim()
      : "";
  const captionNode = node.content.find((child) => isRecord(child) && child.type === "figcaption");
  const caption = captionNode ? collectText(captionNode).trim() : "";
  const detail = alt || caption;
  return detail ? `[рисунок: ${detail}]` : "[рисунок]";
}

export function blockTexts(doc: unknown): Map<string, BlockText> {
  const result = new Map<string, BlockText>();

  function walk(node: unknown): void {
    if (!isRecord(node)) return;
    const type = typeof node.type === "string" ? node.type : "";
    const blockId = typeof node.attrs?.blockId === "string" ? node.attrs.blockId : null;
    if (blockId && isBlockNodeType(type)) {
      if (type === "horizontalRule") {
        result.set(blockId, { type, text: "[линия]" });
      } else if (type === "figure") {
        result.set(blockId, { type, text: figureLabel(node) });
      } else if (directInlineText(node)) {
        result.set(blockId, { type, text: collectText(node) });
      } else {
        // Containers (lists, tables, quotes) show their text blocks one per line.
        result.set(blockId, { type, text: textLines(node).join("\n") });
      }
    }
    if (Array.isArray(node.content)) {
      for (const child of node.content) walk(child);
    }
  }

  walk(doc);
  return result;
}

const changeLabels: Record<DiffBlock["change"], string> = {
  added: "Добавлено",
  removed: "Удалено",
  changed: "Изменено",
  unchanged: "Без изменений",
};

const authorKindLabels: Record<AuthorKind, string> = {
  human: "человек",
  agent: "агент",
};

const MISSING = "(текст блока недоступен)";
const changeColors: Record<DiffBlock["change"], string> = {
  added: "green",
  removed: "red",
  changed: "yellow",
  unchanged: "gray",
};

const authorAccent: Record<AuthorKind, string> = {
  agent: "violet",
  human: "blue",
};

function BlockLine({ text, kind }: { text: string | undefined; kind: "old" | "new" | "same" }) {
  const style = { whiteSpace: "pre-wrap" as const };
  if (text === undefined) {
    return (
      <Text size="sm" fs="italic" c="dimmed">
        {MISSING}
      </Text>
    );
  }
  if (kind === "old") {
    return (
      <Text size="sm" c="red.9" td="line-through" style={style}>
        {text}
      </Text>
    );
  }
  return (
    <Text size="sm" c={kind === "new" ? "green.9" : "dimmed"} style={style}>
      {text}
    </Text>
  );
}

function DiffBlockRow({
  block,
  fromTexts,
  toTexts,
}: {
  block: DiffBlock;
  fromTexts: Map<string, BlockText>;
  toTexts: Map<string, BlockText>;
}) {
  const from = fromTexts.get(block.blockId)?.text;
  const to = toTexts.get(block.blockId)?.text;
  if (block.change === "unchanged") return <BlockLine text={to ?? from} kind="same" />;

  const color = changeColors[block.change];
  const authorBorder =
    block.authorKind && (block.change === "added" || block.change === "changed")
      ? authorAccent[block.authorKind]
      : color;
  const authorTestId =
    block.authorKind === "agent"
      ? "diff-block-author-agent"
      : block.authorKind === "human"
        ? "diff-block-author-human"
        : undefined;
  return (
    <Paper
      p="xs"
      radius="sm"
      bg={`${color}.0`}
      data-testid={authorTestId}
      style={{ borderLeft: `3px solid var(--mantine-color-${authorBorder}-6)` }}
    >
      <Group gap="xs" mb={4}>
        <Text size="xs" fw={700} c={`${color}.9`}>
          {changeLabels[block.change]}
        </Text>
        {block.authorKind && (
          <Badge
            size="xs"
            variant="light"
            color={authorAccent[block.authorKind] ?? "gray"}
          >
            {authorKindLabels[block.authorKind] ?? block.authorKind}
          </Badge>
        )}
      </Group>
      <Stack gap={4}>
        {block.change !== "added" && <BlockLine text={from} kind="old" />}
        {block.change !== "removed" && <BlockLine text={to} kind="new" />}
      </Stack>
    </Paper>
  );
}

function renderBlocks(
  blocks: DiffBlock[],
  fromTexts: Map<string, BlockText>,
  toTexts: Map<string, BlockText>,
): ReactNode[] {
  const nodes: ReactNode[] = [];
  let i = 0;
  while (i < blocks.length) {
    const block = blocks[i]!;
    if (block.change !== "unchanged") {
      nodes.push(
        <DiffBlockRow
          key={`${block.blockId}-${i}`}
          block={block}
          fromTexts={fromTexts}
          toTexts={toTexts}
        />,
      );
      i += 1;
      continue;
    }
    // Collapse runs of unchanged blocks longer than 3.
    let j = i;
    while (j < blocks.length && blocks[j]!.change === "unchanged") j += 1;
    const run = blocks.slice(i, j);
    if (run.length > 3) {
      nodes.push(
        <CollapsedUnchanged
          key={`unchanged-${i}`}
          blocks={run}
          fromTexts={fromTexts}
          toTexts={toTexts}
        />,
      );
    } else {
      for (let k = i; k < j; k++) {
        const b = blocks[k]!;
        nodes.push(
          <DiffBlockRow
            key={`${b.blockId}-${k}`}
            block={b}
            fromTexts={fromTexts}
            toTexts={toTexts}
          />,
        );
      }
    }
    i = j;
  }
  return nodes;
}

function CollapsedUnchanged({
  blocks,
  fromTexts,
  toTexts,
}: {
  blocks: DiffBlock[];
  fromTexts: Map<string, BlockText>;
  toTexts: Map<string, BlockText>;
}) {
  const [open, setOpen] = useState(false);
  if (open) {
    return (
      <Stack gap={4}>
        <Button size="compact-xs" variant="subtle" color="gray" onClick={() => setOpen(false)}>
          Скрыть без изменений
        </Button>
        {blocks.map((block, index) => (
          <DiffBlockRow
            key={`${block.blockId}-${index}`}
            block={block}
            fromTexts={fromTexts}
            toTexts={toTexts}
          />
        ))}
      </Stack>
    );
  }
  return (
    <Button size="compact-xs" variant="subtle" color="gray" onClick={() => setOpen(true)}>
      … ещё {blocks.length} без изменений
    </Button>
  );
}

export function VersionDiffView({
  fromId,
  toId,
  onClose,
}: {
  fromId: string;
  toId: string;
  onClose: () => void;
}) {
  const diffQuery = useQuery({
    queryKey: ["versionDiff", fromId, toId],
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/versions/{a}/diff/{b}", {
          params: { path: { a: fromId, b: toId } },
        }),
      ),
  });
  const fromQuery = useQuery({
    queryKey: ["version", fromId],
    queryFn: async () =>
      unwrap(await apiClient.GET("/versions/{id}", { params: { path: { id: fromId } } })),
  });
  const toQuery = useQuery({
    queryKey: ["version", toId],
    queryFn: async () =>
      unwrap(await apiClient.GET("/versions/{id}", { params: { path: { id: toId } } })),
  });

  const isPending = diffQuery.isPending || fromQuery.isPending || toQuery.isPending;
  const error = diffQuery.error ?? fromQuery.error ?? toQuery.error;

  if (isPending) {
    return (
      <Center mih={120}>
        <Loader aria-label="Загрузка сравнения" />
      </Center>
    );
  }
  if (error || !diffQuery.data || !fromQuery.data || !toQuery.data) {
    const message =
      error instanceof ApiError ? error.message : "Не удалось загрузить сравнение версий.";
    return (
      <Alert color="red" title="Не удалось загрузить сравнение">
        <Stack gap="sm" align="flex-start">
          <Text size="sm">{message}</Text>
          <Button
            size="xs"
            variant="light"
            onClick={() => {
              void diffQuery.refetch();
              void fromQuery.refetch();
              void toQuery.refetch();
            }}
          >
            Повторить
          </Button>
        </Stack>
      </Alert>
    );
  }

  const fromTexts = blockTexts(fromQuery.data.doc);
  const toTexts = blockTexts(toQuery.data.doc);

  return (
    <Stack gap="sm">
      <Group justify="space-between" align="flex-start" wrap="wrap">
        <Text fw={500}>Результат сравнения</Text>
        <Button variant="default" size="xs" onClick={onClose}>
          Закрыть
        </Button>
      </Group>
      <Group gap="sm">
        {(Object.keys(changeLabels) as DiffBlock["change"][]).map((change) => (
          <Badge key={change} color={changeColors[change]} variant="light">
            {changeLabels[change]}
          </Badge>
        ))}
      </Group>
      <Group gap="sm">
        <Badge color="violet" variant="light">
          Правки агента
        </Badge>
        <Badge color="blue" variant="light">
          Правки человека
        </Badge>
      </Group>
      <Stack gap={6}>{renderBlocks(diffQuery.data.blocks, fromTexts, toTexts)}</Stack>
    </Stack>
  );
}
