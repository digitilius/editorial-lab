// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import assert from 'node:assert/strict';
import { describe, it } from 'node:test';

import {
  editlabAssignmentPropertyClearPayload,
  needsEditlabCleanup,
} from '../../main/frontend/bpmn-editor/editlab-extension/behaviors/editlabCleanupLogic';

describe('needsEditlabCleanup', () => {
  it('requires cleanup for non user tasks', () => {
    assert.equal(needsEditlabCleanup('bpmn:ServiceTask'), true);
    assert.equal(needsEditlabCleanup('bpmn:UserTask'), false);
  });
});

describe('editlabAssignmentPropertyClearPayload', () => {
  it('returns null when no editlab attrs', () => {
    assert.equal(editlabAssignmentPropertyClearPayload({}), null);
  });

  it('clears prefixed keys when executor is set', () => {
    const payload = editlabAssignmentPropertyClearPayload({
      get: (key) => (key === 'editlab:executor' ? 'author' : ''),
    });
    assert.deepEqual(payload, {
      'editlab:executor': undefined,
      'editlab:pool': undefined,
    });
  });

  it('clears when pool is set via bare property', () => {
    const payload = editlabAssignmentPropertyClearPayload({ pool: 'p1' });
    assert.deepEqual(payload, {
      'editlab:executor': undefined,
      'editlab:pool': undefined,
    });
  });
});
