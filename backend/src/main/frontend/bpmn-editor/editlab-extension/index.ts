// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { ModuleDeclaration } from 'didi';

import editlabDescriptor from './moddle/editlabDescriptor';

import {
  createEditlabExecutorOptionsModule,
  type ExecutorOptionsFactory,
} from './assignment/EditlabExecutorOptionsService';
import { listExecutorOptions } from './assignment/executorMapping';
import { EditlabCleanupBehaviorModule } from './behaviors/EditlabCleanupBehavior';
import { EditlabAssignmentProviderModule } from './properties/EditlabAssignmentProvider';

export interface EditlabExtensionOptions {
  getExecutorOptions?: ExecutorOptionsFactory;
}

export interface EditlabExtensionBundle {
  additionalModules: ModuleDeclaration[];
  moddleExtensions: Record<string, object>;
}

export function createEditlabExtension(
  options: EditlabExtensionOptions = {},
): EditlabExtensionBundle {
  const getExecutorOptions: ExecutorOptionsFactory =
    options.getExecutorOptions ?? (() => listExecutorOptions());

  return {
    moddleExtensions: {
      editlab: editlabDescriptor as object,
    },
    additionalModules: [
      createEditlabExecutorOptionsModule(getExecutorOptions),
      EditlabAssignmentProviderModule,
      EditlabCleanupBehaviorModule,
    ],
  };
}
