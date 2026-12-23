// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

/** @jsxImportSource @bpmn-io/properties-panel/preact */

import { SelectEntry } from '@bpmn-io/properties-panel';
import { jsx } from '@bpmn-io/properties-panel/preact/jsx-runtime';
import { useEffect, useState } from '@bpmn-io/properties-panel/preact/hooks';

import { useService } from 'bpmn-js-properties-panel';

import type { EditlabExecutorOptionsService } from '../assignment/EditlabExecutorOptionsService';
import { mergeUnknownOption } from '../assignment/executorOptions';
import {
  buildAssignmentUpdate,
  isKnownExecutor,
  resolveExecutor,
} from '../assignment/executorMapping';

export function EditlabExecutorSelect(props: {
  element: { businessObject: Record<string, unknown> };
  id: string;
}) {
  const { element, id } = props;
  const modeling = useService('modeling') as {
    updateProperties: (el: unknown, props: Record<string, unknown>) => void;
  };
  const eventBus = useService('eventBus') as {
    on: (event: string, priority: number, fn: () => void) => void;
    off: (event: string, fn: () => void) => void;
  };
  const translate = useService('translate') as (key: string) => string;
  const executorOptionsService = useService(
    'editlabExecutorOptionsService',
  ) as EditlabExecutorOptionsService;

  const [, setRevision] = useState(0);

  useEffect(() => {
    const bump = () => setRevision((n) => n + 1);
    eventBus.on('commandStack.changed', 500, bump);
    return () => eventBus.off('commandStack.changed', bump);
  }, [eventBus]);

  const getOptions = () => {
    const current = resolveExecutor(element.businessObject);
    const unknownPrefix = translate('Unknown executor value');
    return mergeUnknownOption(
      executorOptionsService.getOptions(),
      current,
      (value) => `${unknownPrefix}: ${value}`,
    );
  };

  return jsx(SelectEntry, {
    id,
    element,
    label: translate('Executor'),
    getOptions,
    getValue: () => resolveExecutor(element.businessObject),
    setValue: (value: string) => {
      const current = resolveExecutor(element.businessObject);
      if (value === current && !isKnownExecutor(value)) {
        return;
      }
      modeling.updateProperties(element, buildAssignmentUpdate(value));
    },
  });
}
