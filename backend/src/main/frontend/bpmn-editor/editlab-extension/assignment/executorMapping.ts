// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

export const EXECUTOR = {
  author: 'author',
  writer: 'writer',
  officeEditors: 'officeEditors',
} as const;

export type ExecutorValue = (typeof EXECUTOR)[keyof typeof EXECUTOR] | '';

const FLOWABLE = {
  assigneeAuthor: '${authorId}',
  assigneeWriter: '${writerId}',
  candidateGroupsOffice: '${officeId}:editor',
} as const;

const KNOWN_EXECUTORS = new Set<string>([
  '',
  EXECUTOR.author,
  EXECUTOR.writer,
  EXECUTOR.officeEditors,
]);

export type BusinessObjectLike = {
  get?: (key: string) => unknown;
  executor?: string;
  pool?: string;
};

function readAttr(businessObject: BusinessObjectLike, key: string): string {
  const value = businessObject.get?.(key);
  return typeof value === 'string' ? value : '';
}

function readEditlabExecutor(businessObject: BusinessObjectLike): string {
  const prefixed = readAttr(businessObject, 'editlab:executor');
  if (prefixed !== '') {
    return prefixed;
  }
  const bare = businessObject.executor;
  return typeof bare === 'string' ? bare : '';
}

function isBlank(value: string): boolean {
  return value === '';
}

/**
 * Display value for the executor picker: stored editlab executor or Flowable-only inference.
 * Never mutates the model (no write on import/load).
 */
export function resolveExecutor(businessObject: BusinessObjectLike): string {
  const stored = readEditlabExecutor(businessObject);
  if (stored !== '') {
    return stored;
  }

  const assignee = readAttr(businessObject, 'flowable:assignee');
  const candidateGroups = readAttr(businessObject, 'flowable:candidateGroups');
  const candidateUsers = readAttr(businessObject, 'flowable:candidateUsers');

  if (!isBlank(candidateUsers)) {
    return '';
  }

  if (assignee === FLOWABLE.assigneeAuthor && isBlank(candidateGroups)) {
    return EXECUTOR.author;
  }
  if (assignee === FLOWABLE.assigneeWriter && isBlank(candidateGroups)) {
    return EXECUTOR.writer;
  }
  if (candidateGroups === FLOWABLE.candidateGroupsOffice && isBlank(assignee)) {
    return EXECUTOR.officeEditors;
  }

  return '';
}

export function isKnownExecutor(value: string): boolean {
  return KNOWN_EXECUTORS.has(value);
}

/** Static picker options; keep labels in sync with BpmnExecutorOptions (Java). */
export function listExecutorOptions(): Array<{ value: string; label: string }> {
  return [
    { value: '', label: '— не задано —' },
    { value: EXECUTOR.author, label: 'Автор (${authorId})' },
    { value: EXECUTOR.writer, label: 'Агент-писатель (${writerId})' },
    { value: EXECUTOR.officeEditors, label: 'Редакторы редакции (${officeId}:editor)' },
  ];
}

/**
 * Properties payload for a single modeling.updateProperties call.
 * editlab:pool is intentionally never cleared here (reserved; cleanup in 7.6).
 */
export function buildAssignmentUpdate(executorValue: string): Record<string, unknown> {
  if (executorValue === '') {
    return {
      'editlab:executor': undefined,
      'flowable:assignee': undefined,
      'flowable:candidateGroups': undefined,
      'flowable:candidateUsers': undefined,
    };
  }

  if (executorValue === EXECUTOR.author) {
    return {
      'editlab:executor': EXECUTOR.author,
      'flowable:assignee': FLOWABLE.assigneeAuthor,
      'flowable:candidateGroups': undefined,
      'flowable:candidateUsers': undefined,
    };
  }

  if (executorValue === EXECUTOR.writer) {
    return {
      'editlab:executor': EXECUTOR.writer,
      'flowable:assignee': FLOWABLE.assigneeWriter,
      'flowable:candidateGroups': undefined,
      'flowable:candidateUsers': undefined,
    };
  }

  if (executorValue === EXECUTOR.officeEditors) {
    return {
      'editlab:executor': EXECUTOR.officeEditors,
      'flowable:candidateGroups': FLOWABLE.candidateGroupsOffice,
      'flowable:assignee': undefined,
      'flowable:candidateUsers': undefined,
    };
  }

  // Unknown executor: persist editlab only; Flowable attrs unchanged unless user picks a known option.
  return {
    'editlab:executor': executorValue,
  };
}
