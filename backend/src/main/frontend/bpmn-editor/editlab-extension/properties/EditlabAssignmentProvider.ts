// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Group, isSelectEntryEdited } from '@bpmn-io/properties-panel';

import { FLOWABLE_PROPERTY_GROUPS } from '@digitilius/flowable-bpmn-editor';

import { is } from 'bpmn-js/lib/util/ModelUtil';

import { EditlabExecutorSelect } from './EditlabExecutorSelect';

const EDITLAB_ASSIGNMENT_GROUP_ID = 'editlab-assignment';
const HIGH_PRIORITY = 1500;

class EditlabAssignmentProvider {
  static $inject = ['propertiesPanel', 'translate'];

  constructor(
    propertiesPanel: {
      registerProvider: (priority: number, provider: unknown) => void;
    },
    private readonly translate: (key: string) => string,
  ) {
    propertiesPanel.registerProvider(HIGH_PRIORITY, this);
  }

  getGroups(element: unknown) {
    return (groups: Array<{ id: string }>) => {
      if (!is(element as object, 'bpmn:UserTask')) {
        return groups;
      }

      const assignmentGroup = {
        id: EDITLAB_ASSIGNMENT_GROUP_ID,
        label: this.translate('Executor'),
        component: Group,
        shouldOpen: true,
        entries: [
          {
            id: 'editlab-executor',
            component: EditlabExecutorSelect,
            isEdited: isSelectEntryEdited,
          },
        ],
      };

      const flowableAssignmentIndex = groups.findIndex(
        (g) => g.id === FLOWABLE_PROPERTY_GROUPS.assignment,
      );
      if (flowableAssignmentIndex >= 0) {
        groups.splice(flowableAssignmentIndex + 1, 0, assignmentGroup);
        return groups;
      }

      const generalIndex = groups.findIndex((g) => g.id === 'general');
      if (generalIndex >= 0) {
        groups.splice(generalIndex + 1, 0, assignmentGroup);
        return groups;
      }

      groups.unshift(assignmentGroup);
      return groups;
    };
  }
}

export const EditlabAssignmentProviderModule = {
  __init__: ['editlabAssignmentProvider'],
  editlabAssignmentProvider: ['type', EditlabAssignmentProvider],
};
