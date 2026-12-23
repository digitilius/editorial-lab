// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { FlowableBpmnEditor } from '@digitilius/flowable-bpmn-editor';

import { coerceExecutorOptions, DATA_PROVIDER_KEY } from './editlab-extension/assignment/executorOptions';
import { createEditlabExtension } from './editlab-extension';
import { EDITLAB_TRANSLATIONS } from './editlab-extension/locale/editlabTranslations';

const MAX_ZOOM = 4;
const MIN_ZOOM = 0.2;
const ZOOM_FACTOR = 1.2;

type BpmnEditorHost = HTMLElement & {
  $server?: {
    onEditorStateChanged(
      canUndo: boolean,
      canRedo: boolean,
      dirty: boolean,
    ): Promise<unknown>;
  };
};

type HostState = {
  editor?: FlowableBpmnEditor;
  pendingXml?: string | null;
  unsubscribers?: Array<() => void>;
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

function pushEditorState(host: HTMLElement): void {
  const editor = hostState.get(host)?.editor;
  if (!editor) {
    return;
  }
  const server = (host as BpmnEditorHost).$server;
  void server?.onEditorStateChanged?.(editor.canUndo(), editor.canRedo(), editor.isDirty());
}

function triggerClientDownload(content: string, filename: string, mimeType: string): void {
  const blob = new Blob([content], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  URL.revokeObjectURL(url);
}

async function importXml(editor: FlowableBpmnEditor, xml: string, host: HTMLElement): Promise<void> {
  try {
    await editor.importXML(xml);
    editor.fitToView();
    editor.markClean();
    pushEditorState(host);
  } catch (error) {
    console.error('BPMN import failed', error);
  }
}

export async function init(
  host: HTMLElement,
  canvas: HTMLElement,
  properties: HTMLElement,
  xml?: string | null,
  executorOptionsJson?: string | null,
): Promise<void> {
  const state = stateFor(host);
  if (state.unsubscribers) {
    for (const unsubscribe of state.unsubscribers) {
      unsubscribe();
    }
    state.unsubscribers = undefined;
  }
  if (state.editor) {
    state.editor.destroy();
    state.editor = undefined;
  }
  const options = coerceExecutorOptions(executorOptionsJson);
  const editlab = createEditlabExtension({
    getExecutorOptions: () => options,
  });
  const editor = new FlowableBpmnEditor({
    container: canvas,
    propertiesPanelContainer: properties,
    locale: { locale: 'ru', translations: EDITLAB_TRANSLATIONS },
    dataProviders: { [DATA_PROVIDER_KEY]: options },
    additionalModules: editlab.additionalModules,
    moddleExtensions: editlab.moddleExtensions,
  });
  state.editor = editor;
  const unsubscribers: Array<() => void> = [];
  unsubscribers.push(editor.on('historyChanged', () => pushEditorState(host)));
  unsubscribers.push(editor.on('changed', () => pushEditorState(host)));
  state.unsubscribers = unsubscribers;

  const toImport = xml ?? state.pendingXml;
  state.pendingXml = undefined;
  if (toImport) {
    await importXml(editor, toImport, host);
  } else {
    pushEditorState(host);
  }
}

export async function setXml(host: HTMLElement, xml: string): Promise<void> {
  const state = stateFor(host);
  state.pendingXml = xml;
  if (state.editor) {
    await importXml(state.editor, xml, host);
  }
}

export async function exportXml(host: HTMLElement): Promise<string | null> {
  const state = hostState.get(host);
  if (!state?.editor) {
    return null;
  }
  return state.editor.exportXML();
}

export function undo(host: HTMLElement): void {
  hostState.get(host)?.editor?.undo();
}

export function redo(host: HTMLElement): void {
  hostState.get(host)?.editor?.redo();
}

export function zoomIn(host: HTMLElement): void {
  const editor = hostState.get(host)?.editor;
  if (!editor) {
    return;
  }
  const z = editor.zoom();
  editor.zoom(Math.min(z * ZOOM_FACTOR, MAX_ZOOM));
}

export function zoomOut(host: HTMLElement): void {
  const editor = hostState.get(host)?.editor;
  if (!editor) {
    return;
  }
  const z = editor.zoom();
  editor.zoom(Math.max(z / ZOOM_FACTOR, MIN_ZOOM));
}

export function fitToView(host: HTMLElement): void {
  hostState.get(host)?.editor?.fitToView();
}

export async function downloadXml(host: HTMLElement, filename: string): Promise<void> {
  const editor = hostState.get(host)?.editor;
  if (!editor) {
    return;
  }
  const content = await editor.exportXML();
  triggerClientDownload(content, filename, 'application/bpmn20-xml;charset=utf-8');
}

export async function downloadSvg(host: HTMLElement, filename: string): Promise<void> {
  const editor = hostState.get(host)?.editor;
  if (!editor) {
    return;
  }
  const content = await editor.exportSVG();
  triggerClientDownload(content, filename, 'image/svg+xml;charset=utf-8');
}

export function destroy(host: HTMLElement): void {
  const state = hostState.get(host);
  if (state?.unsubscribers) {
    for (const unsubscribe of state.unsubscribers) {
      unsubscribe();
    }
  }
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
  undo: typeof undo;
  redo: typeof redo;
  zoomIn: typeof zoomIn;
  zoomOut: typeof zoomOut;
  fitToView: typeof fitToView;
  downloadXml: typeof downloadXml;
  downloadSvg: typeof downloadSvg;
  destroy: typeof destroy;
};
