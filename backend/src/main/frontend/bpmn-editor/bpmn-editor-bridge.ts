// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { FlowableBpmnEditor } from '@digitilius/flowable-bpmn-editor';

type HostState = {
  editor?: FlowableBpmnEditor;
  pendingXml?: string | null;
};

const hostState = new WeakMap<HTMLElement, HostState>();

function stateFor(host: HTMLElement): HostState {
  let state = hostState.get(host);
  if (!state) {
    state = {};
    hostState.set(host, state);
  }
  return state;
}

async function importXml(editor: FlowableBpmnEditor, xml: string): Promise<void> {
  try {
    await editor.importXML(xml);
    editor.fitToView();
  } catch (error) {
    console.error('BPMN import failed', error);
  }
}

export async function init(
  host: HTMLElement,
  canvas: HTMLElement,
  properties: HTMLElement,
  xml?: string | null,
): Promise<void> {
  const state = stateFor(host);
  if (state.editor) {
    state.editor.destroy();
    state.editor = undefined;
  }
  const editor = new FlowableBpmnEditor({
    container: canvas,
    propertiesPanelContainer: properties,
  });
  state.editor = editor;
  const toImport = xml ?? state.pendingXml;
  state.pendingXml = undefined;
  if (toImport) {
    await importXml(editor, toImport);
  }
}

export async function setXml(host: HTMLElement, xml: string): Promise<void> {
  const state = stateFor(host);
  state.pendingXml = xml;
  if (state.editor) {
    await importXml(state.editor, xml);
  }
}

export async function exportXml(host: HTMLElement): Promise<string | null> {
  const state = hostState.get(host);
  if (!state?.editor) {
    return null;
  }
  return state.editor.exportXML();
}

export function destroy(host: HTMLElement): void {
  const state = hostState.get(host);
  if (state?.editor) {
    state.editor.destroy();
  }
  hostState.delete(host);
}

export type EditlabBpmnEditorGlobal = {
  FlowableBpmnEditor: typeof FlowableBpmnEditor;
  init: typeof init;
  setXml: typeof setXml;
  exportXml: typeof exportXml;
  destroy: typeof destroy;
};
