// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.Styleguide;
import io.jmix.core.DataManager;
import io.jmix.core.security.SystemAuthenticator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service("editlab_OfficeStyleguideService")
public class OfficeStyleguideService {

    public static final String CHECK_SUFFIX_HEADER =
            "### Editorial styleguide (office rules for style and wording; follow them where they apply to this task)";

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;

    public OfficeStyleguideService(DataManager dataManager, SystemAuthenticator systemAuthenticator) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
    }

    public List<Styleguide> findActiveAttached(UUID officeId) {
        if (officeId == null) {
            return List.of();
        }
        return systemAuthenticator.withSystem(() -> dataManager.load(Styleguide.class)
                .query("""
                        select sg from editlab_OfficeSettings s
                        join s.styleguides sg
                        where s.office.id = :officeId
                          and (sg.active is null or sg.active = true)
                        order by sg.name, sg.id
                        """)
                .parameter("officeId", officeId)
                .list());
    }

    public String renderPromptBlock(UUID officeId) {
        List<Styleguide> guides = findActiveAttached(officeId);
        if (guides.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (Styleguide guide : guides) {
            if (guide == null) {
                continue;
            }
            String content = guide.getContent();
            if (content == null || content.isBlank()) {
                continue;
            }
            if (!out.isEmpty()) {
                out.append("\n\n");
            }
            String name = guide.getName() == null ? "" : guide.getName().trim();
            out.append("## ").append(name).append("\n").append(content.trim());
        }
        return out.toString().trim();
    }

    public String renderCheckSuffix(UUID officeId) {
        String block = renderPromptBlock(officeId);
        if (block.isEmpty()) {
            return "";
        }
        return CHECK_SUFFIX_HEADER + "\n" + block;
    }
}