// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { FindingSeverity, FindingStatus, FindingType } from "./findingsSource";

const TYPE_LABELS: Record<FindingType, string> = {
  typography: "Типографика",
  style: "Стиль",
  glossary: "Глоссарий",
  requirement: "Требование",
  fact: "Факт",
  risk: "Риск",
  ai_signal: "AI-сигнал",
  gap: "Пробел",
  comment: "Комментарий",
};

const SEVERITY_LABELS: Record<FindingSeverity, string> = {
  mandatory: "Обязательная",
  advisory: "Рекомендация",
};

const STATUS_LABELS: Record<FindingStatus, string> = {
  open: "Открыта",
  inProgress: "В работе",
  accepted: "Принята",
  rejected: "Отклонена",
  withdrawn: "Снята",
  outdated: "Устарела",
};

export const labelFindingType = (type: FindingType): string => TYPE_LABELS[type];
export const labelFindingSeverity = (severity: FindingSeverity): string => SEVERITY_LABELS[severity];
export const labelFindingStatus = (status: FindingStatus): string => STATUS_LABELS[status];