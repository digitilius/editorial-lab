// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Button,
  Card,
  Group,
  Loader,
  SegmentedControl,
  Stack,
  Text,
  Title,
} from "@mantine/core";
import { useState } from "react";
import { Navigate, useNavigate } from "react-router-dom";

import { ApiError } from "../api/problem";
import { useMe } from "../auth/useMe";
import { usePatchOnboarding } from "../auth/usePatchOnboarding";
import type { components } from "../api/schema";
import {
  demoArticleIdForOffice,
  effectiveWorkMode,
  resolveOfficeId,
} from "../office/workMode";

type StartFlow = components["schemas"]["StartFlow"];
type WorkMode = components["schemas"]["WorkMode"];

const FLOW_CARDS: {
  flow: StartFlow;
  title: string;
  subtitle: string;
}[] = [
  {
    flow: "CHECK_TEXT",
    title: "Проверить свой текст",
    subtitle: "Вставьте черновик и запустите проверки редакции",
  },
  {
    flow: "WRITER",
    title: "Написать с ИИ-писателем",
    subtitle: "Соберите материал вместе с писателем по вашим требованиям",
  },
  {
    flow: "DEMO",
    title: "Посмотреть готовый пример",
    subtitle: "Посмотрите демо-материал с замечаниями редактора",
  },
];

function destinationForFlow(
  flow: StartFlow,
  demoArticleId: string | undefined,
): string {
  switch (flow) {
    case "CHECK_TEXT":
      return "/articles/new?mode=paste";
    case "WRITER":
      return "/articles/new?mode=writer";
    case "DEMO":
      return demoArticleId ? `/articles/${demoArticleId}` : "/articles";
    default:
      return "/articles";
  }
}

export function OnboardingPage() {
  const navigate = useNavigate();
  const { data: me, isPending, error } = useMe();
  const patchOnboarding = usePatchOnboarding();
  const [finishing, setFinishing] = useState(false);

  const defaultOfficeId = resolveOfficeId(me);
  const [step, setStep] = useState<1 | 2>(1);
  const [selectedFlow, setSelectedFlow] = useState<StartFlow | null>(null);
  const [workMode, setWorkMode] = useState<WorkMode>(() =>
    me ? effectiveWorkMode(me, defaultOfficeId) : "SOLO",
  );
  const [submitError, setSubmitError] = useState<string | null>(null);

  if (isPending) {
    return (
      <Stack align="center" py="xl">
        <Loader />
        <Text c="dimmed">Загрузка профиля…</Text>
      </Stack>
    );
  }

  if (error) {
    return (
      <Text c="red">
        {error instanceof ApiError ? error.message : "Не удалось загрузить профиль"}
      </Text>
    );
  }

  if (!finishing && me && me.onboarding?.state !== "PENDING") {
    return <Navigate to="/" replace />;
  }

  async function finish(state: "DONE" | "SKIPPED", flow: StartFlow | null) {
    setSubmitError(null);
    setFinishing(true);
    const destination =
      state === "SKIPPED" ? "/articles" : destinationForFlow(flow ?? "DEMO", demoArticleIdForOffice(me, defaultOfficeId));

    try {
      await patchOnboarding.mutateAsync({
        state,
        ...(state === "DONE" && flow ? { preferredStartFlow: flow } : {}),
        ...(state === "DONE" ? { workMode } : {}),
      });
      navigate(destination, { replace: true });
    } catch (err) {
      setFinishing(false);
      setSubmitError(err instanceof ApiError ? err.message : "Не удалось сохранить настройки");
    }
  }

  return (
    <Stack gap="lg" maw={640}>
      <Title order={2}>Добро пожаловать в Editorial Lab</Title>

      {step === 1 ? (
        <>
          <Title order={4}>С чего начнём?</Title>
          <Text c="dimmed">Выберите сценарий. Режим работы можно изменить позже в меню пользователя.</Text>
          <Stack gap="sm">
            {FLOW_CARDS.map((card) => (
              <Card
                key={card.flow}
                withBorder
                padding="md"
                role="button"
                tabIndex={0}
                onClick={() => {
                  setSelectedFlow(card.flow);
                  setStep(2);
                  setWorkMode(effectiveWorkMode(me, defaultOfficeId));
                }}
                onKeyDown={(event) => {
                  if (event.key === "Enter" || event.key === " ") {
                    event.preventDefault();
                    setSelectedFlow(card.flow);
                    setStep(2);
                    setWorkMode(effectiveWorkMode(me, defaultOfficeId));
                  }
                }}
              >
                <Text fw={600}>{card.title}</Text>
                <Text size="sm" c="dimmed">
                  {card.subtitle}
                </Text>
              </Card>
            ))}
          </Stack>
          <Group justify="space-between">
            <Button
              variant="subtle"
              loading={patchOnboarding.isPending}
              onClick={() => void finish("SKIPPED", null)}
            >
              Пропустить
            </Button>
          </Group>
        </>
      ) : (
        <>
          <Title order={4}>Вы один или с командой?</Title>
          <SegmentedControl
            value={workMode}
            onChange={(value) => setWorkMode(value as WorkMode)}
            data={[
              { value: "SOLO", label: "Один" },
              { value: "TEAM", label: "С командой" },
            ]}
          />
          <Text size="sm" c="dimmed">
            {workMode === "SOLO"
              ? "Упрощённый интерфейс: материалы и проверки без командных разделов."
              : "Полный интерфейс редакции: дайджесты, глоссарий и совместная работа."}
          </Text>
          {submitError ? (
            <Text c="red" size="sm">
              {submitError}
            </Text>
          ) : null}
          <Group justify="space-between">
            <Group gap="xs">
              <Button variant="default" onClick={() => setStep(1)} disabled={patchOnboarding.isPending}>
                Назад
              </Button>
              <Button
                variant="subtle"
                loading={patchOnboarding.isPending}
                onClick={() => void finish("SKIPPED", null)}
              >
                Пропустить
              </Button>
            </Group>
            <Button
              loading={patchOnboarding.isPending}
              onClick={() => void finish("DONE", selectedFlow)}
            >
              Начать работу
            </Button>
          </Group>
        </>
      )}
    </Stack>
  );
}