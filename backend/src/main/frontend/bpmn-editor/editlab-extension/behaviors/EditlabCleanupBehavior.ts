// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { is } from 'bpmn-js/lib/util/ModelUtil';

import { editlabAssignmentPropertyClearPayload } from './editlabCleanupLogic';

/**
 * Clears editlab assignment metadata when a shape is morphed away from User Task (undoable).
 */
class EditlabCleanupBehavior {
  static $inject = ['eventBus', 'commandStack'];

  constructor(
    eventBus: { on: (event: string, priority: number, fn: (e: unknown) => void) => void },
    private readonly commandStack: {
      execute: (cmd: string, context: object) => void;
    },
  ) {
    eventBus.on('commandStack.shape.replace.postExecuted', 500, (event) => {
      const context = (event as { context: { newShape: { businessObject: object } } }).context;
      const { newShape } = context;

      if (is(newShape, 'bpmn:UserTask')) {
        return;
      }

      const properties = editlabAssignmentPropertyClearPayload(
        newShape.businessObject as { get?: (key: string) => unknown; executor?: string; pool?: string },
      );
      if (!properties) {
        return;
      }

      this.commandStack.execute('element.updateModdleProperties', {
        element: newShape,
        moddleElement: newShape.businessObject,
        properties,
      });
    });
  }
}

export const EditlabCleanupBehaviorModule = {
  __init__: ['editlabCleanupBehavior'],
  editlabCleanupBehavior: ['type', EditlabCleanupBehavior],
};
