// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only
import "./findingDecorations.css";
import { Extension } from "@tiptap/core";
import type { Node as ProseMirrorNode } from "@tiptap/pm/model";
import { Plugin, PluginKey, type EditorState } from "@tiptap/pm/state";
import { Decoration, DecorationSet } from "@tiptap/pm/view";
import {
  applyLiveTracking,
  computeLivePresentation,
  seedTrackedAnchors,
  trackedToResolvedHits,
  type TrackedAnchor,
} from "./liveAnchorTracking";
export type { FindingLivePresentation } from "./liveAnchorTracking";
import type { FindingLivePresentation } from "./liveAnchorTracking";
import type { Finding, FindingSeverity } from "./findingsSource";

export interface ResolvedAnchorHit { from: number; to: number; point: boolean; findingId: string; severity: FindingSeverity; order: number; }
export interface FindingDecorationsState {
  findings: readonly Finding[];
  selectedFindingId: string | null;
  tracked: TrackedAnchor[];
  resolved: ResolvedAnchorHit[];
  livePresentation: ReadonlyMap<string, FindingLivePresentation>;
  decorations: DecorationSet;
}
export interface FindingDecorationsOptions { findings: readonly Finding[]; }

export const FINDING_SELECTION_META = "findingDecorations.selection";
export const FINDING_SET_FINDINGS_META = "findingDecorations.findings";

export type FindingsPresentationSnapshot = {
  livePresentation: ReadonlyMap<string, FindingLivePresentation>;
  tracked: TrackedAnchor[];
  selectedFindingId: string | null;
};
export const findingDecorationsPluginKey = new PluginKey<FindingDecorationsState>("findingDecorations");
export function getSelectedFindingId(state: EditorState): string | null {
  return findingDecorationsPluginKey.getState(state)?.selectedFindingId ?? null;
}
export function getFindingLivePresentation(state: EditorState): ReadonlyMap<string, FindingLivePresentation> {
  return findingDecorationsPluginKey.getState(state)?.livePresentation ?? new Map();
}
export function getFindingTrackedAnchors(state: EditorState): TrackedAnchor[] {
  return findingDecorationsPluginKey.getState(state)?.tracked ?? [];
}
declare module "@tiptap/core" {
  interface Commands<ReturnType> {
    findingDecorations: {
      selectFinding: (findingId: string | null) => ReturnType;
      setFindings: (findings: readonly Finding[]) => ReturnType;
    };
  }
}

function buildDecorations(doc: ProseMirrorNode, findings: readonly Finding[], resolved: readonly ResolvedAnchorHit[], selectedFindingId: string | null): DecorationSet {
  const byId = new Map(findings.map((finding) => [finding.id, finding]));
  const decorations: Decoration[] = [];
  for (const hit of resolved) {
    const finding = byId.get(hit.findingId);
    if (!finding) continue;
    const classes = ["finding", `finding--${finding.type}`, `finding--${hit.severity}`];
    if (hit.findingId === selectedFindingId) classes.push("finding--selected");
    const className = classes.join(" ");
    const spec = { findingId: hit.findingId, severity: hit.severity, order: hit.order };
    if (hit.point) {
      const toDOM = () => {
        const span = document.createElement("span");
        span.className = `${className} finding--point`;
        span.setAttribute("data-finding", hit.findingId);
        return span;
      };
      decorations.push(Decoration.widget(hit.from, toDOM, { key: `${hit.findingId}:${hit.order}:${hit.findingId === selectedFindingId ? "selected" : ""}`, side: 1, ...spec }));
    } else {
      decorations.push(Decoration.inline(hit.from, hit.to, { class: className, "data-finding": hit.findingId }, spec));
    }
  }
  return DecorationSet.create(doc, decorations);
}
function eventFindingId(event: MouseEvent): string | null {
  const target = event.target as Node | null;
  if (!target) return null;
  const element = typeof (target as Element).closest === "function" ? (target as Element) : target.parentElement;
  return element?.closest("[data-finding]")?.getAttribute("data-finding") ?? null;
}
function pickFinding(state: FindingDecorationsState, pos: number, event: MouseEvent): string | null {
  const fallbackId = eventFindingId(event);
  let best: ResolvedAnchorHit | null = null;
  for (const hit of state.resolved) {
    const covers = hit.point ? hit.from === pos : hit.from <= pos && pos < hit.to;
    if (!covers && hit.findingId !== fallbackId) continue;
    if (!best || (hit.severity === "mandatory" && best.severity === "advisory") ||
      (hit.severity === best.severity && hit.order < best.order)) best = hit;
  }
  return best?.findingId ?? null;
}

function stateFrom(
  findings: readonly Finding[],
  doc: ProseMirrorNode,
  tracked: TrackedAnchor[],
  selectedFindingId: string | null,
): FindingDecorationsState {
  const resolved = trackedToResolvedHits(tracked);
  return {
    findings,
    selectedFindingId,
    tracked,
    resolved,
    livePresentation: computeLivePresentation(findings, tracked),
    decorations: buildDecorations(doc, findings, resolved, selectedFindingId),
  };
}

function createPlugin(findings: readonly Finding[]): Plugin<FindingDecorationsState> {
  return new Plugin<FindingDecorationsState>({
    key: findingDecorationsPluginKey,
    state: {
      init(_config, state) {
        return stateFrom(findings, state.doc, seedTrackedAnchors(findings, state.doc), null);
      },
      apply(tr, prev, _oldState, newState) {
        const findingsMeta = tr.getMeta(FINDING_SET_FINDINGS_META) as readonly Finding[] | undefined;
        const selectionMeta = tr.getMeta(FINDING_SELECTION_META) as string | null | undefined;
        if (findingsMeta === undefined && selectionMeta === undefined && !tr.docChanged) {
          return prev;
        }

        let findings: readonly Finding[];
        let tracked: TrackedAnchor[];
        let selectedFindingId: string | null;

        if (findingsMeta !== undefined) {
          findings = findingsMeta;
          tracked = seedTrackedAnchors(findings, newState.doc);
          if (selectionMeta !== undefined) {
            selectedFindingId = selectionMeta;
          } else {
            selectedFindingId =
              prev.selectedFindingId !== null &&
              findings.some((finding) => finding.id === prev.selectedFindingId)
                ? prev.selectedFindingId
                : null;
          }
        } else {
          findings = prev.findings;
          tracked = tr.docChanged
            ? applyLiveTracking(tr, prev.tracked, newState.doc)
            : prev.tracked;
          selectedFindingId = selectionMeta === undefined ? prev.selectedFindingId : selectionMeta;
        }

        return stateFrom(findings, newState.doc, tracked, selectedFindingId);
      },
    },
    props: {
      decorations(state) { return findingDecorationsPluginKey.getState(state)?.decorations; },
      handleClick(view, pos, event) {
        const state = findingDecorationsPluginKey.getState(view.state);
        const findingId = state ? pickFinding(state, pos, event) : null;
        if (findingId) view.dispatch(view.state.tr.setMeta(FINDING_SELECTION_META, findingId).setMeta("addToHistory", false));
        return false;
      },
    },
  });
}

export const FindingDecorations = Extension.create<FindingDecorationsOptions>({
  name: "findingDecorations",
  addOptions() { return { findings: [] }; },
  addCommands() {
    return {
      selectFinding: (findingId) => ({ tr, dispatch }) => {
        if (dispatch) tr.setMeta(FINDING_SELECTION_META, findingId).setMeta("addToHistory", false);
        return true;
      },
      setFindings: (findings) => ({ tr, dispatch }) => {
        if (dispatch) {
          tr.setMeta(FINDING_SET_FINDINGS_META, findings).setMeta("addToHistory", false);
        }
        return true;
      },
    };
  },
  addProseMirrorPlugins() { return [createPlugin(this.options.findings)]; },
});