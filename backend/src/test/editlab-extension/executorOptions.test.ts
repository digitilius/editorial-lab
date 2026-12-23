// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import assert from 'node:assert/strict';
import { describe, it } from 'node:test';

import {
  coerceExecutorOptions,
  mergeUnknownOption,
} from '../../main/frontend/bpmn-editor/editlab-extension/assignment/executorOptions';
import { EXECUTOR, listExecutorOptions } from '../../main/frontend/bpmn-editor/editlab-extension/assignment/executorMapping';

describe('coerceExecutorOptions', () => {
  it('parses valid JSON string', () => {
    const input = JSON.stringify([{ value: EXECUTOR.author, label: 'Автор' }]);
    const options = coerceExecutorOptions(input);
    assert.equal(options.length, 1);
    assert.equal(options[0].value, EXECUTOR.author);
  });

  it('accepts pre-parsed array', () => {
    const options = coerceExecutorOptions([{ value: '', label: '— не задано —' }]);
    assert.equal(options[0].label, '— не задано —');
  });

  it('falls back on malformed JSON', () => {
    assert.deepEqual(coerceExecutorOptions('{bad'), listExecutorOptions());
  });

  it('falls back on empty array', () => {
    assert.deepEqual(coerceExecutorOptions([]), listExecutorOptions());
  });

  it('falls back on invalid rows', () => {
    assert.deepEqual(coerceExecutorOptions([{ value: 1, label: 'x' }]), listExecutorOptions());
  });

  it('falls back on null', () => {
    assert.deepEqual(coerceExecutorOptions(null), listExecutorOptions());
  });
});

describe('mergeUnknownOption', () => {
  it('appends unknown executor row', () => {
    const base = listExecutorOptions();
    const merged = mergeUnknownOption(base, 'x', (v) => `?: ${v}`);
    assert.equal(merged.length, base.length + 1);
    assert.equal(merged[merged.length - 1].value, 'x');
  });

  it('skips known values', () => {
    const base = listExecutorOptions();
    assert.equal(mergeUnknownOption(base, EXECUTOR.author, () => '').length, base.length);
  });
});
