// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { ModuleDeclaration } from 'didi';

import editlabDescriptor from './moddle/editlabDescriptor';

import { EditlabAssignmentProviderModule } from './properties/EditlabAssignmentProvider';

export interface EditlabExtensionBundle {
  additionalModules: ModuleDeclaration[];
  moddleExtensions: Record<string, object>;
}

export function createEditlabExtension(): EditlabExtensionBundle {
  return {
    moddleExtensions: {
      editlab: editlabDescriptor as object,
    },
    additionalModules: [EditlabAssignmentProviderModule],
  };
}
