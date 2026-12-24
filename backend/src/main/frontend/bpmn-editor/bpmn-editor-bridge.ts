// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  FlowableBpmnEditor,
  type Diagnostic,
  type ExternalValidator,
  type Locale,
} from '@digitilius/flowable-bpmn-editor';

import { coerceExecutorOptions, DATA_PROVIDER_KEY } from './editlab-extension/assignment/executorOptions';
import { createEditlabExtension } from './editlab-extension';
import {
  EDITLAB_TRANSLATIONS,
  EDITLAB_TRANSLATIONS_EN,
} from './editlab-extension/locale/editlabTranslations';

const MAX_ZOOM = 4;
const MIN_ZOOM = 0.2;
const ZOOM_FACTOR = 1.2;

const RPC_FAILURE_MESSAGE =
  'Не удалось выполнить серверную проверку BPMN. Повторите позже.';

type BpmnEditorHost = HTMLElement & {
  $server?: {
    onEditorStateChanged(
      canUndo: boolean,
      canRedo: boolean,
      dirty: boolean,
    ): Promise<unknown>;
    validateBpmn(xml: string): Promise<string>;
  };
};

type HostState = {
  editor?: FlowableBpmnEditor;
  pendingXml?: string | null;
  unsubscribers?: Array<() => void>;
  issuesPanel?: HTMLElement;
  validationPerformed?: boolean;
};

type ServerValidationCache = {
  lastValidatedXml: string | null;
  cachedDiagnostics: Diagnostic[];
  nextRequestId: number;
  lastAppliedRequestId: number;
};

const hostState = new WeakMap<HTMLElement, HostState>();
const validationCache = new WeakMap<HTMLElement, ServerValidationCache>();

function stateFor(host: HTMLElement): HostState {
  let state = hostState.get(host);
  if (!state) {
    state = {};
    hostState.set(host, state);
  }
  return state;
}

function cacheFor(host: HTMLElement): ServerValidationCache {
  let cache = validationCache.get(host);
  if (!cache) {
    cache = {
      lastValidatedXml: null,
      cachedDiagnostics: [],
      nextRequestId: 0,
      lastAppliedRequestId: 0,
    };
    validationCache.set(host, cache);
  }
  return cache;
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

type ValidationIssueJson = {
  code?: string;
  message?: string;
  elementId?: string;
};

type ValidationResultJson = {
  errors?: ValidationIssueJson[];
  warnings?: ValidationIssueJson[];
};

function mapIssueToDiagnostic(
  issue: ValidationIssueJson,
  severity: Diagnostic['severity'],
): Diagnostic {
  return {
    severity,
    source: 'external',
    message: issue.message ?? '',
    ...(issue.elementId ? { elementId: issue.elementId } : {}),
  };
}

function parseValidationJson(json: string): Diagnostic[] {
  const parsed = JSON.parse(json) as ValidationResultJson;
  const errors = (parsed.errors ?? []).map((issue) => mapIssueToDiagnostic(issue, 'error'));
  const warnings = (parsed.warnings ?? []).map((issue) => mapIssueToDiagnostic(issue, 'warning'));
  return [...errors, ...warnings];
}

function createServerValidator(host: HTMLElement): ExternalValidator {
  return async () => {
    const server = (host as BpmnEditorHost).$server;
    if (!server?.validateBpmn) {
      return [];
    }
    const editor = hostState.get(host)?.editor;
    if (!editor) {
      return [];
    }

    let xml: string;
    try {
      xml = await editor.exportXML();
    } catch {
      return [
        {
          severity: 'error',
          source: 'external',
          message: RPC_FAILURE_MESSAGE,
        },
      ];
    }

    const cache = cacheFor(host);
    if (xml === cache.lastValidatedXml && cache.lastValidatedXml !== null) {
      return cache.cachedDiagnostics;
    }

    const requestId = ++cache.nextRequestId;
    try {
      const json = await server.validateBpmn(xml);
      if (requestId < cache.lastAppliedRequestId) {
        return cache.cachedDiagnostics;
      }
      const diagnostics = parseValidationJson(json);
      cache.lastValidatedXml = xml;
      cache.cachedDiagnostics = diagnostics;
      cache.lastAppliedRequestId = requestId;
      const state = stateFor(host);
      state.validationPerformed = true;
      renderIssuesPanel(host, diagnostics);
      return diagnostics;
    } catch {
      const failure: Diagnostic[] = [
        {
          severity: 'error',
          source: 'external',
          message: RPC_FAILURE_MESSAGE,
        },
      ];
      // Do not cache RPC failures, so the next validation retries the server call.
      if (requestId >= cache.lastAppliedRequestId) {
        cache.lastValidatedXml = null;
        cache.cachedDiagnostics = failure;
        cache.lastAppliedRequestId = requestId;
        const state = stateFor(host);
        state.validationPerformed = true;
        renderIssuesPanel(host, failure);
      }
      return failure;
    }
  };
}

function renderIssuesPanel(host: HTMLElement, diagnostics: Diagnostic[]): void {
  const panel = stateFor(host).issuesPanel;
  const editor = hostState.get(host)?.editor;
  if (!panel) {
    return;
  }

  while (panel.firstChild) {
    panel.removeChild(panel.firstChild);
  }

  const state = stateFor(host);
  if (!state.validationPerformed) {
    const empty = document.createElement('p');
    empty.className = 'editlab-bpmn-editor__issues-placeholder';
    empty.textContent = 'Проверка ещё не выполнялась';
    panel.appendChild(empty);
    return;
  }

  const external = diagnostics.filter((d) => d.source === 'external');
  const errors = external.filter((d) => d.severity === 'error');
  const warnings = external.filter((d) => d.severity === 'warning');

  if (errors.length === 0 && warnings.length === 0) {
    const ok = document.createElement('p');
    ok.className = 'editlab-bpmn-editor__issues-placeholder';
    ok.textContent = 'Ошибок и предупреждений нет';
    panel.appendChild(ok);
    return;
  }

  if (errors.length > 0) {
    panel.appendChild(createIssuesSection('Ошибки', errors.length, errors, editor));
  }
  if (warnings.length > 0) {
    panel.appendChild(createIssuesSection('Предупреждения', warnings.length, warnings, editor));
  }
}

function createIssuesSection(
  title: string,
  count: number,
  items: Diagnostic[],
  editor: FlowableBpmnEditor | undefined,
): HTMLElement {
  const section = document.createElement('section');
  section.className = 'editlab-bpmn-editor__issues-section';

  const heading = document.createElement('h3');
  heading.className = 'editlab-bpmn-editor__issues-heading';
  heading.textContent = `${title} (${count})`;
  section.appendChild(heading);

  const list = document.createElement('ul');
  list.className = 'editlab-bpmn-editor__issues-list';

  for (const item of items) {
    const li = document.createElement('li');
    li.className =
      item.severity === 'error'
        ? 'editlab-bpmn-editor__issues-item editlab-bpmn-editor__issues-item--error'
        : 'editlab-bpmn-editor__issues-item editlab-bpmn-editor__issues-item--warning';

    if (item.elementId && editor) {
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'editlab-bpmn-editor__issues-button';
      button.textContent = item.message;
      const elementId = item.elementId;
      button.addEventListener('click', () => {
        editor.focusElement(elementId);
      });
      li.appendChild(button);
    } else {
      const text = document.createElement('span');
      text.className = 'editlab-bpmn-editor__issues-text';
      text.textContent = item.message;
      li.appendChild(text);
    }
    list.appendChild(li);
  }

  section.appendChild(list);
  return section;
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

function resolveEditorLocale(languageTag?: string | null): {
  locale: Locale;
  translations?: Record<string, string>;
} {
  const lang = (languageTag ?? 'ru').toLowerCase().split('-')[0];
  if (lang === 'ru') {
    return { locale: 'ru', translations: EDITLAB_TRANSLATIONS };
  }
  if (lang === 'en') {
    return { locale: 'en', translations: EDITLAB_TRANSLATIONS_EN };
  }
  return { locale: 'en' };
}

export async function init(
  host: HTMLElement,
  canvas: HTMLElement,
  properties: HTMLElement,
  xml?: string | null,
  executorOptionsJson?: string | null,
  issuesPanel?: HTMLElement | null,
  uiLanguage?: string | null,
): Promise<void> {
  const state = stateFor(host);
  state.issuesPanel = issuesPanel ?? undefined;
  state.validationPerformed = false;
  validationCache.delete(host);
  renderIssuesPanel(host, []);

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
  const localeOptions = resolveEditorLocale(uiLanguage);
  const editor = new FlowableBpmnEditor({
    container: canvas,
    propertiesPanelContainer: properties,
    locale: {
      locale: localeOptions.locale,
      ...(localeOptions.translations
        ? { translations: localeOptions.translations }
        : {}),
    },
    dataProviders: { [DATA_PROVIDER_KEY]: options },
    additionalModules: editlab.additionalModules,
    moddleExtensions: editlab.moddleExtensions,
    externalValidators: [createServerValidator(host)],
  });
  state.editor = editor;
  const unsubscribers: Array<() => void> = [];
  unsubscribers.push(editor.on('historyChanged', () => pushEditorState(host)));
  unsubscribers.push(editor.on('changed', () => pushEditorState(host)));
  unsubscribers.push(
    editor.on('diagnostics', (payload) => {
      const diagnostics = (payload as { diagnostics?: Diagnostic[] } | undefined)?.diagnostics ?? [];
      renderIssuesPanel(host, diagnostics);
    }),
  );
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
  validationCache.delete(host);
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

export async function validate(host: HTMLElement): Promise<void> {
  const editor = hostState.get(host)?.editor;
  if (!editor) {
    return;
  }
  const diagnostics = await editor.validate();
  const state = stateFor(host);
  state.validationPerformed = true;
  renderIssuesPanel(host, diagnostics);
}

export function focusElement(host: HTMLElement, elementId: string): void {
  hostState.get(host)?.editor?.focusElement(elementId);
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

export function notifyCanvasResized(host: HTMLElement): void {
  const editor = hostState.get(host)?.editor;
  editor?.get<{ resized(): void }>('canvas')?.resized();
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
  validationCache.delete(host);
}

export type EditlabBpmnEditorGlobal = {
  FlowableBpmnEditor: typeof FlowableBpmnEditor;
  init: typeof init;
  setXml: typeof setXml;
  exportXml: typeof exportXml;
  validate: typeof validate;
  focusElement: typeof focusElement;
  undo: typeof undo;
  redo: typeof redo;
  zoomIn: typeof zoomIn;
  zoomOut: typeof zoomOut;
  fitToView: typeof fitToView;
  downloadXml: typeof downloadXml;
  downloadSvg: typeof downloadSvg;
  destroy: typeof destroy;
  resize: typeof notifyCanvasResized;
};