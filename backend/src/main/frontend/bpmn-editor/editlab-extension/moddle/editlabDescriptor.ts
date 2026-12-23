// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

const editlabDescriptor = {
  name: 'Editlab',
  uri: 'https://digitilius.ru/editorial-lab/bpmn',
  prefix: 'editlab',
  xml: {
    tagAlias: 'lowerCase',
  },
  types: [
    {
      name: 'EditlabAssignment',
      extends: ['bpmn:UserTask'],
      properties: [
        {
          name: 'executor',
          isAttr: true,
          type: 'String',
        },
        {
          name: 'pool',
          isAttr: true,
          type: 'String',
        },
      ],
    },
  ],
} as const;

export default editlabDescriptor;
