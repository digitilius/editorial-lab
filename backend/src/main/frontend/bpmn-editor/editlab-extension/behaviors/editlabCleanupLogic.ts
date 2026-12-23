// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import type { BusinessObjectLike } from '../assignment/executorMapping';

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

function readEditlabPool(businessObject: BusinessObjectLike): string {
  const prefixed = readAttr(businessObject, 'editlab:pool');
  if (prefixed !== '') {
    return prefixed;
  }
  const bare = businessObject.pool;
  return typeof bare === 'string' ? bare : '';
}

export function needsEditlabCleanup(elementType: string): boolean {
  return elementType !== 'bpmn:UserTask';
}

/** Payload for element.updateModdleProperties when editlab assignment attrs should be cleared. */
export function editlabAssignmentPropertyClearPayload(
  businessObject: BusinessObjectLike,
): Record<string, undefined> | null {
  const hasExecutor = readEditlabExecutor(businessObject) !== '';
  const hasPool = readEditlabPool(businessObject) !== '';
  if (!hasExecutor && !hasPool) {
    return null;
  }
  return {
    'editlab:executor': undefined,
    'editlab:pool': undefined,
  };
}
