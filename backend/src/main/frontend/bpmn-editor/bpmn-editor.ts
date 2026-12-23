// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { FlowableBpmnEditor } from '@digitilius/flowable-bpmn-editor';
import '@digitilius/flowable-bpmn-editor/styles.css';
import {
  destroy,
  exportXml,
  init,
  setXml,
  type EditlabBpmnEditorGlobal,
} from './bpmn-editor-bridge';

export { FlowableBpmnEditor };

const globalBridge: EditlabBpmnEditorGlobal = {
  FlowableBpmnEditor,
  init,
  setXml,
  exportXml,
  destroy,
};

(window as unknown as Record<string, unknown>).EditlabBpmnEditor = globalBridge;
