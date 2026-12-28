// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Button,
  FileInput,
  Group,
  SegmentedControl,
  Select,
  Stack,
  Text,
  TextInput,
  Textarea,
  Title,
} from "@mantine/core";
import { useQueryClient } from "@tanstack/react-query";
import { useEffect, useMemo, useRef, useState, type FormEvent } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";

import { ApiError } from "../api/problem";
import {
  DOCX_ACCEPT,
  ImportFailedError,
  ImportTimeoutError,
  MAX_DOCX_BYTES,
  createFromImport,
  createFromPaste,
  createFromWriter,
  splitServerErrors,
  uploadDocx,
  type TextFormat,
} from "../articles/createArticle";
import { useMe } from "../auth/useMe";

type SourceMode = "paste" | "upload" | "writer";

interface FieldState {
  office: string | null;
  title: string;
  requirementsText: string;
  deadline: string;
  text: string;
  textFormat: TextFormat;
  file: File | null;
}

const initialFields: FieldState = {
  office: null,
  title: "",
  requirementsText: "",
  deadline: "",
  text: "",
  textFormat: "plain",
  file: null,
};

function isDocxFile(file: File): boolean {
  return file.name.toLowerCase().endsWith(".docx");
}

function PasteSource(props: {
  value: string;
  format: TextFormat;
  error?: string;
  disabled?: boolean;
  onChange: (value: string) => void;
  onFormatChange: (value: TextFormat) => void;
}) {
  return (
    <Stack gap="xs">
      <Textarea
        label="Текст"
        placeholder="Вставьте текст материала"
        value={props.value}
        onChange={(event) => props.onChange(event.currentTarget.value)}
        error={props.error}
        autosize
        minRows={10}
        disabled={props.disabled}
      />
      <Stack gap={4}>
        <Text size="sm" fw={500}>
          Формат
        </Text>
        <SegmentedControl
          value={props.format}
          onChange={(value) => props.onFormatChange(value as TextFormat)}
          disabled={props.disabled}
          data={[
            { value: "plain", label: "Обычный текст" },
            { value: "markdown", label: "Markdown" },
          ]}
        />
        <Text size="xs" c="dimmed">
          {props.format === "plain"
            ? "каждая строка сохраняется как есть"
            : "разметка разбирается как при импорте; картинки из вставки не переносятся"}
        </Text>
      </Stack>
    </Stack>
  );
}

function UploadSource(props: {
  value: File | null;
  error?: string;
  disabled?: boolean;
  onChange: (value: File | null) => void;
}) {
  return (
    <FileInput
      label="Файл docx"
      placeholder="Выберите файл .docx"
      value={props.value}
      onChange={props.onChange}
      accept={DOCX_ACCEPT}
      clearable
      error={props.error}
      disabled={props.disabled}
    />
  );
}

export function NewArticlePage() {
  const { data: me } = useMe();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [searchParams] = useSearchParams();

  const initialModeParam = searchParams.get("mode");
  const [mode, setMode] = useState<SourceMode>(
    initialModeParam === "paste" || initialModeParam === "writer" || initialModeParam === "upload"
      ? initialModeParam
      : "paste",
  );
  const [fields, setFields] = useState<FieldState>(initialFields);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<string | null>(null);
  // Warnings of a failed import; null when the last import did not fail.
  const [importFailure, setImportFailure] = useState<string[] | null>(null);
  const [lastImport, setLastImport] = useState<{
    office: string;
    file: File;
    id: string;
    warnings: string[];
  } | null>(null);
  const [submitting, setSubmitting] = useState<"idle" | "importing" | "creating">("idle");
  const submitControllerRef = useRef<AbortController | null>(null);

  useEffect(() => {
    return () => {
      submitControllerRef.current?.abort();
    };
  }, []);

  const offices = useMemo(() => {
    // One option per office from the active memberships.
    const byId = new Map<string, string>();
    for (const membership of me?.memberships ?? []) {
      if (membership.active !== false && !byId.has(membership.office.id)) {
        byId.set(membership.office.id, membership.office.name);
      }
    }
    return [...byId].map(([value, label]) => ({ value, label }));
  }, [me]);

  // Use the user's default office only when it is still among the active offices.
  const defaultOffice = offices.some((o) => o.value === me?.defaultOffice) ? me?.defaultOffice : undefined;
  const selectedOffice = fields.office ?? defaultOffice ?? offices[0]?.value ?? null;

  function setField<K extends keyof FieldState>(key: K, value: FieldState[K]) {
    setFields((prev) => ({ ...prev, [key]: value }));
    setErrors((prev) => {
      if (!prev[key]) {
        return prev;
      }
      const next = { ...prev };
      delete next[key];
      return next;
    });
    if (key === "file" || key === "office") {
      setLastImport(null);
    }
  }

  function validate(): Record<string, string> {
    const next: Record<string, string> = {};
    if (!selectedOffice) {
      next.office = "Выберите редакцию";
    }
    if (!fields.title.trim()) {
      next.title = "Введите название";
    }
    if (mode === "paste") {
      if (!fields.text.trim()) {
        next.text = "Вставьте текст";
      }
    } else if (mode === "upload") {
      if (!fields.file) {
        next.file = "Выберите файл";
      } else if (!isDocxFile(fields.file)) {
        next.file = "Нужен файл .docx";
      } else if (fields.file.size > MAX_DOCX_BYTES) {
        next.file = "Файл больше 20 МБ";
      }
    } else if (!fields.requirementsText.trim()) {
      next.requirementsText = "Укажите требования для писателя";
    }
    return next;
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSubmitError(null);
    setImportFailure(null);

    const nextErrors = validate();
    if (Object.keys(nextErrors).length > 0) {
      setErrors(nextErrors);
      return;
    }

    const office = selectedOffice as string;
    const title = fields.title.trim();
    const requirementsText = fields.requirementsText;
    const deadline = fields.deadline;

    const controller = new AbortController();
    submitControllerRef.current = controller;

    try {
      let article;
      let warnings: string[] = [];
      if (mode === "paste") {
        setSubmitting("creating");
        article = await createFromPaste({
          office,
          title,
          text: fields.text,
          textFormat: fields.textFormat,
          requirementsText,
          deadline,
        });
      } else if (mode === "writer") {
        setSubmitting("creating");
        article = await createFromWriter({
          office,
          title,
          requirementsText,
          deadline,
        });
      } else {
        const file = fields.file as File;
        const reusedImport =
          lastImport && lastImport.office === office && lastImport.file === file ? lastImport : null;
        let importId: string;
        if (reusedImport) {
          // Reuse a completed import when only article fields changed after a failed create.
          importId = reusedImport.id;
          warnings = reusedImport.warnings;
          setSubmitting("creating");
        } else {
          setSubmitting("importing");
          const imported = await uploadDocx(office, file, { signal: controller.signal });
          // The user left the page during the import: do not create the article.
          if (controller.signal.aborted) return;
          warnings = imported.warnings ?? [];
          setLastImport({ office, file, id: imported.id, warnings });
          setSubmitting("creating");
          importId = imported.id;
        }
        article = await createFromImport({
          office,
          title,
          importId,
          requirementsText,
          deadline,
        });
      }

      // The article exists now, so refresh the lists even if the user has already left the page.
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["actions"] }),
        queryClient.invalidateQueries({ queryKey: ["articles"] }),
      ]);
      // Do not redirect a user who has already left this page.
      if (controller.signal.aborted) return;
      void navigate(`/articles/${article.id}`, { state: warnings.length > 0 ? { importWarnings: warnings } : undefined });
    } catch (error) {
      if (controller.signal.aborted) return;
      if (error instanceof ImportFailedError) {
        setImportFailure(error.warnings);
        return;
      }
      if (error instanceof ImportTimeoutError) {
        setSubmitError("Импорт не завершился, попробуйте ещё раз");
        return;
      }
      // Only fields with an input in the current mode can show a server error next to it;
      // every other message goes to the general alert so nothing is dropped.
      const visibleFields = new Set([
        "office",
        "title",
        "requirementsText",
        "deadline",
        ...(mode === "paste" ? (["text"] as const) : mode === "upload" ? (["file"] as const) : []),
      ]);
      const { fields: serverFieldErrors, other } = splitServerErrors(error, visibleFields);
      if (Object.keys(serverFieldErrors).length > 0) {
        setErrors(serverFieldErrors);
      }
      if (serverFieldErrors.file) {
        setLastImport(null); // the server rejected the import, upload again next time
      }
      if (other.length > 0) {
        setSubmitError(other.join(" "));
      } else if (Object.keys(serverFieldErrors).length === 0) {
        setSubmitError(error instanceof ApiError ? error.message : "Не удалось создать материал. Попробуйте ещё раз.");
      }
    } finally {
      if (!controller.signal.aborted) {
        setSubmitting("idle");
      }
    }
  }

  const busy = submitting !== "idle";

  return (
    <Stack gap="md" maw={760}>
      <Title order={2}>Новый материал</Title>

      <form onSubmit={(event) => void handleSubmit(event)}>
        <Stack gap="md">
          <Select
            label="Редакция"
            placeholder="Выберите редакцию"
            data={offices}
            value={selectedOffice}
            onChange={(value) => setField("office", value)}
            error={errors.office}
            disabled={busy}
          />

          <TextInput
            label="Название"
            placeholder="Название материала"
            value={fields.title}
            onChange={(event) => setField("title", event.currentTarget.value)}
            error={errors.title}
            disabled={busy}
          />

          <Textarea
            label="Требования"
            placeholder="Что важно учесть в материале"
            value={fields.requirementsText}
            onChange={(event) => setField("requirementsText", event.currentTarget.value)}
            error={errors.requirementsText}
            autosize
            minRows={2}
            disabled={busy}
          />

          <TextInput
            label="Срок"
            type="date"
            value={fields.deadline}
            onChange={(event) => setField("deadline", event.currentTarget.value)}
            error={errors.deadline}
            disabled={busy}
          />

          <Stack gap="xs">
            <Text size="sm" fw={500}>
              Источник
            </Text>
            <SegmentedControl
              value={mode}
              onChange={(value) => {
                setMode(value as SourceMode);
                setErrors({});
                setSubmitError(null);
                setLastImport(null);
              }}
              data={[
                { value: "paste", label: "Вставить текст" },
                { value: "upload", label: "Загрузить docx" },
                { value: "writer", label: "Поручить писателю" },
              ]}
              disabled={busy}
            />
          </Stack>

          {mode === "paste" ? (
            <PasteSource
              value={fields.text}
              format={fields.textFormat}
              error={errors.text}
              disabled={busy}
              onChange={(value) => setField("text", value)}
              onFormatChange={(value) => setField("textFormat", value)}
            />
          ) : mode === "upload" ? (
            <UploadSource
              value={fields.file}
              error={errors.file}
              disabled={busy}
              onChange={(value) => setField("file", value)}
            />
          ) : null}

          {mode === "writer" ? (
            <Text size="sm" c="dimmed">
              Кратко опишите тему и угол материала — писатель опирается на эти требования.
            </Text>
          ) : null}

          {importFailure && (
            <Alert color="red" title="Не удалось импортировать файл">
              <Stack gap={4}>
                {importFailure.map((warning, index) => (
                  <Text key={`${index}-${warning}`} size="sm">
                    {warning}
                  </Text>
                ))}
              </Stack>
            </Alert>
          )}

          {submitError && (
            <Alert color="red" title="Не удалось создать материал">
              {submitError}
            </Alert>
          )}

          <Group>
            <Button type="submit" loading={busy}>
              {submitting === "importing"
                ? "Импортируем файл…"
                : submitting === "creating"
                  ? "Создаём материал…"
                  : "Создать материал"}
            </Button>
          </Group>
        </Stack>
      </form>
    </Stack>
  );
}
