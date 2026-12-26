// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Button,
  Group,
  Loader,
  Paper,
  Radio,
  Stack,
  Text,
  Textarea,
  TextInput,
  Title,
} from "@mantine/core";
import type { Editor } from "@tiptap/core";
import { useMemo, useState } from "react";

import { useMe } from "../auth";
import { isEditorInOffice } from "../digests/officeAccess";
import type { Finding } from "../findings/findingsApi";
import type { TrackedAnchor } from "../findings/liveAnchorTracking";
import { labelDictionaryEntryStatus } from "./glossaryLabels";
import { glossaryErrorMessage } from "./glossaryErrorMessage";
import { applyGlossaryInArticle, planGlossaryApplyInArticle } from "./glossaryApplyInArticle";
import {
  glossaryVariantOptions,
  initialVariantSelection,
  isCustomVariantValue,
  resolveChosenPreferred,
} from "./glossaryVariantOptions";
import { useGlossaryDecisionSubmit } from "./useGlossaryDecisionSubmit";
import { useGlossaryEntryDetail } from "./useGlossaryEntryDetail";

export function GlossaryDecisionCard({
  entryId,
  articleId,
  editor,
  tracked,
  findings,
  canEditArticle,
  compact = false,
}: {
  entryId: string;
  articleId?: string;
  editor?: Editor | null;
  tracked?: readonly TrackedAnchor[];
  findings?: readonly Finding[];
  canEditArticle?: boolean;
  compact?: boolean;
}) {
  const { data: me } = useMe();
  const detailQuery = useGlossaryEntryDetail(entryId);
  const detail = detailQuery.data;
  const officeId = detail?.officeId;
  const canDecide = officeId != null && isEditorInOffice(me, officeId);

  const [variantDraft, setVariantDraft] = useState<{
    entryId: string;
    selected: string;
    custom: string;
  } | null>(null);
  const [rationale, setRationale] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [applyCount, setApplyCount] = useState<number | null>(null);
  const [submitUnavailableMessage, setSubmitUnavailableMessage] = useState<string | null>(null);

  const entryForVariants = detail?.entry;
  const defaultVariant = entryForVariants ? initialVariantSelection(entryForVariants) : "";
  const variantForEntry =
    variantDraft != null && variantDraft.entryId === entryForVariants?.id ? variantDraft : null;
  const selectedVariant = variantForEntry?.selected ?? defaultVariant;
  const customVariant = variantForEntry?.custom ?? "";

  function setSelectedVariant(value: string) {
    if (!entryForVariants?.id) return;
    setVariantDraft((prev) => ({
      entryId: entryForVariants.id!,
      selected: value,
      custom: prev != null && prev.entryId === entryForVariants.id ? prev.custom : "",
    }));
  }

  function setCustomVariant(value: string) {
    if (!entryForVariants?.id) return;
    setVariantDraft((prev) => ({
      entryId: entryForVariants.id!,
      selected: prev != null && prev.entryId === entryForVariants.id ? prev.selected : defaultVariant,
      custom: value,
    }));
  }

  const chosenPreferred = useMemo(
    () => resolveChosenPreferred(selectedVariant, customVariant),
    [selectedVariant, customVariant],
  );

  const applyCandidates = useMemo(() => {
    if (!editor || !chosenPreferred || !findings || !tracked) return [];
    return planGlossaryApplyInArticle(editor, entryId, chosenPreferred, findings, tracked);
  }, [editor, entryId, chosenPreferred, findings, tracked]);

  const showApply =
    canDecide &&
    canEditArticle === true &&
    articleId != null &&
    editor != null &&
    findings != null &&
    tracked != null;

  const submit = useGlossaryDecisionSubmit({
    articleId,
    onSuccess: () => {
      setError(null);
      setRationale("");
    },
    onError: (err) => {
      if (err instanceof Error && err.message === "DECISION_UNAVAILABLE") {
        setSubmitUnavailableMessage(
          "Решение недоступно: термин не на согласовании или согласование проходит через задачу процесса.",
        );
        return;
      }
      setError(glossaryErrorMessage(err, "decision"));
    },
  });

  const decisionBlockedHint = useMemo(() => {
    if (submitUnavailableMessage) return submitUnavailableMessage;
    if (!detail || !canDecide) return null;
    const approveEnabled = (detail.actionPanel.buttons ?? []).some(
      (b) => b.action === "approve" && b.enabled,
    );
    if (approveEnabled || detail.directDecisionAllowed) return null;
    if (detail.entry.status !== "PENDING_REVIEW") return "Термин не ожидает решения.";
    return "Согласование термина выполняется через задачу в «Мои действия»; кнопки станут доступны при открытой задаче.";
  }, [detail, canDecide, submitUnavailableMessage]);

  const decisionButtonsDisabled =
    !canDecide ||
    submit.isPending ||
    !!decisionBlockedHint ||
    (detail != null &&
      !(detail.directDecisionAllowed || (detail.actionPanel.buttons ?? []).some((b) => b.enabled)));

  function onApplyInArticle() {
    if (!editor || !chosenPreferred) return;
    const count = applyGlossaryInArticle(editor, applyCandidates);
    setApplyCount(count);
    setError(null);
  }

  function submitDecision(decision: "approve" | "reject") {
    if (!detail) return;
    if (decision === "approve" && !chosenPreferred) return;
    setError(null);
    submit.mutate({ detail, decision, rationale: rationale.trim(), preferred: chosenPreferred ?? "" });
  }

  if (detailQuery.isPending) {
    return <Loader size="sm" aria-label="Загрузка термина" />;
  }

  if (detailQuery.isError) {
    return (
      <Alert color="red" title="Ошибка">
        {glossaryErrorMessage(detailQuery.error, "detail")}
      </Alert>
    );
  }

  if (!detail) {
    return null;
  }

  const entry = detail.entry;
  const variantOptions = glossaryVariantOptions(entry);

  return (
    <Paper withBorder p={compact ? "sm" : "md"} radius="md" data-testid="glossary-decision-card">
      <Stack gap="sm">
        {!compact ? (
          <div>
            <Title order={4}>{entry.term}</Title>
            <Text size="sm" c="dimmed">
              {labelDictionaryEntryStatus(entry.status)}
            </Text>
          </div>
        ) : (
          <Text size="sm" fw={600}>
            Термин: {entry.term}
          </Text>
        )}

        {canDecide ? (
          <>
            <Radio.Group
              label="Вариант для утверждения"
              value={selectedVariant}
              onChange={setSelectedVariant}
            >
              <Stack gap={4} mt={4}>
                {variantOptions.map((option) => (
                  <Radio key={option.value} value={option.value} label={option.label} />
                ))}
              </Stack>
            </Radio.Group>
            {isCustomVariantValue(selectedVariant) ? (
              <TextInput
                label="Другой вариант"
                value={customVariant}
                onChange={(event) => setCustomVariant(event.currentTarget.value)}
              />
            ) : null}
            <Textarea
              label="Обоснование"
              value={rationale}
              onChange={(event) => setRationale(event.currentTarget.value)}
              minRows={2}
              autosize
            />
            {showApply ? (
              <Stack gap={4}>
                <Button
                  variant="light"
                  size="sm"
                  disabled={!chosenPreferred || applyCandidates.length === 0}
                  onClick={onApplyInArticle}
                >
                  Применить во всём тексте
                </Button>
                {applyCount != null ? (
                  <Text size="xs" c="dimmed">
                    Затронуто вхождений: {applyCount}
                  </Text>
                ) : null}
              </Stack>
            ) : null}
            {decisionBlockedHint ? (
              <Text size="sm" c="dimmed">
                {decisionBlockedHint}
              </Text>
            ) : null}
            {error ? (
              <Alert color="red" title="Ошибка">
                {error}
              </Alert>
            ) : null}
            <Group>
              <Button
                disabled={decisionButtonsDisabled || !chosenPreferred}
                loading={submit.isPending}
                onClick={() => submitDecision("approve")}
              >
                Утвердить
              </Button>
              <Button
                variant="default"
                disabled={decisionButtonsDisabled}
                loading={submit.isPending}
                onClick={() => submitDecision("reject")}
              >
                Отклонить
              </Button>
            </Group>
          </>
        ) : (
          <Stack gap={4}>
            <Text size="sm">
              Утверждённый вариант: {entry.preferred?.trim() || "—"}
            </Text>
            <Text size="sm" c="dimmed">
              {labelDictionaryEntryStatus(entry.status)}
            </Text>
          </Stack>
        )}
      </Stack>
    </Paper>
  );
}