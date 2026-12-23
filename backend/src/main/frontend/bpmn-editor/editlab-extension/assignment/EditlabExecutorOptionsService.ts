// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { ExecutorOption } from './executorOptions';

export type ExecutorOptionsFactory = () => ExecutorOption[];

export class EditlabExecutorOptionsService {
  constructor(private readonly factory: ExecutorOptionsFactory) {}

  getOptions(): ExecutorOption[] {
    return this.factory();
  }
}

export function createEditlabExecutorOptionsModule(factory: ExecutorOptionsFactory) {
  const service = new EditlabExecutorOptionsService(factory);
  return {
    __init__: ['editlabExecutorOptionsService'],
    editlabExecutorOptionsService: ['value', service],
  };
}
