// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.mapper;

import com.digitilius.editoriallab.api.generated.model.Outline;
import com.digitilius.editoriallab.api.generated.model.OutlineItem;
import com.digitilius.editoriallab.service.OutlineState;
import com.digitilius.editoriallab.service.OutlineState.StoredOutlineItem;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component("editlab_OutlineApiMapper")
public class OutlineApiMapper {

    public Outline toApi(OutlineState state) {
        List<OutlineItem> items = toApiItems(state.items());
        Outline outline = new Outline(items);
        outline.setRevision(state.revision());
        outline.setThesis(state.thesis());
        outline.setAngle(state.angle());
        return outline;
    }

    private static List<OutlineItem> toApiItems(List<StoredOutlineItem> stored) {
        List<OutlineItem> items = new ArrayList<>(stored.size());
        for (StoredOutlineItem node : stored) {
            OutlineItem item = new OutlineItem(node.text());
            if (node.id() != null && !node.id().isBlank()) {
                item.setId(node.id());
            }
            List<OutlineItem> children = toApiItems(node.children());
            if (!children.isEmpty()) {
                item.setChildren(children);
            } else {
                item.setChildren(new ArrayList<>());
            }
            items.add(item);
        }
        return items;
    }
}