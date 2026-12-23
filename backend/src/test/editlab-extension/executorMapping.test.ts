// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import assert from 'node:assert/strict';
import { describe, it } from 'node:test';

import {
  EXECUTOR,
  buildAssignmentUpdate,
  isKnownExecutor,
  resolveExecutor,
} from '../../main/frontend/bpmn-editor/editlab-extension/assignment/executorMapping';

function bo(attrs: Record<string, string> = {}): { get: (key: string) => string } {
  return {
    get: (key: string) => attrs[key] ?? '',
  };
}

describe('resolveExecutor', () => {
  it('returns stored editlab:executor', () => {
    assert.equal(resolveExecutor(bo({ 'editlab:executor': EXECUTOR.writer })), EXECUTOR.writer);
  });

  it('infers author from flowable assignee when no candidate users', () => {
    assert.equal(
      resolveExecutor(bo({ 'flowable:assignee': '${authorId}' })),
      EXECUTOR.author,
    );
  });

  it('does not infer when candidateUsers is set', () => {
    assert.equal(
      resolveExecutor(
        bo({
          'flowable:assignee': '${authorId}',
          'flowable:candidateUsers': 'u1',
        }),
      ),
      '',
    );
  });

  it('infers office editors from candidate groups', () => {
    assert.equal(
      resolveExecutor(bo({ 'flowable:candidateGroups': '${officeId}:editor' })),
      EXECUTOR.officeEditors,
    );
  });
});

describe('isKnownExecutor', () => {
  it('recognises catalog values', () => {
    assert.equal(isKnownExecutor(''), true);
    assert.equal(isKnownExecutor(EXECUTOR.author), true);
    assert.equal(isKnownExecutor('custom'), false);
  });
});

describe('buildAssignmentUpdate', () => {
  it('clears flowable fields when executor cleared', () => {
    const update = buildAssignmentUpdate('');
    assert.equal(update['editlab:executor'], undefined);
    assert.equal(update['flowable:assignee'], undefined);
  });

  it('maps author to flowable assignee', () => {
    const update = buildAssignmentUpdate(EXECUTOR.author);
    assert.equal(update['editlab:executor'], EXECUTOR.author);
    assert.equal(update['flowable:assignee'], '${authorId}');
  });

  it('persists unknown executor on editlab only', () => {
    const update = buildAssignmentUpdate('legacy-role');
    assert.equal(update['editlab:executor'], 'legacy-role');
    assert.equal('flowable:assignee' in update, false);
  });
});
