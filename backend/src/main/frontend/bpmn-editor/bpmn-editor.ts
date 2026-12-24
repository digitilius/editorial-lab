// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { FlowableBpmnEditor } from '@digitilius/flowable-bpmn-editor';
import '@digitilius/flowable-bpmn-editor/styles.css';
import {
  destroy,
  downloadSvg,
  downloadXml,
  exportXml,
  fitToView,
  focusElement,
  init,
  notifyCanvasResized,
  redo,
  setXml,
  undo,
  validate,
  zoomIn,
  zoomOut,
  type EditlabBpmnEditorGlobal,
} from './bpmn-editor-bridge';

export { FlowableBpmnEditor };

const globalBridge: EditlabBpmnEditorGlobal = {
  FlowableBpmnEditor,
  init,
  setXml,
  exportXml,
  validate,
  focusElement,
  undo,
  redo,
  zoomIn,
  zoomOut,
  fitToView,
  downloadXml,
  downloadSvg,
  destroy,
  resize: notifyCanvasResized,
};

(window as unknown as Record<string, unknown>).EditlabBpmnEditor = globalBridge;