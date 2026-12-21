// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.style;

import com.digitilius.editoriallab.checks.model.BlockEngine;
import com.digitilius.editoriallab.checks.model.BlockScope;
import com.digitilius.editoriallab.checks.registry.CheckBlockRegistry;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = "editorial-lab.checks.style.stamps.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(AuthenticatedAsAdmin.class)
class Step412StyleStampsBlockRegistryTest {

    @Autowired
    CheckBlockRegistry registry;

    @Test
    void styleStampsBlockRegisteredAmongStyleBlocks() {
        Optional<CheckBlock> block = registry.findById("style.stamps");
        assertThat(block).isPresent();
        assertThat(block.get().descriptor().checkType()).isEqualTo(CheckType.STYLE);
        assertThat(block.get().descriptor().engine()).isEqualTo(BlockEngine.HYBRID);
        assertThat(block.get().descriptor().scope()).isEqualTo(BlockScope.BLOCK);
        assertThat(block.get().descriptor().promptCodes()).containsExactly("check.style_stamps");
        assertThat(block.get().descriptor().timeout()).isEqualTo(Duration.ofMinutes(5));
        assertThat(block.get().descriptor().autoFixCapable()).isFalse();
        assertThat(block.get().descriptor().version()).isEqualTo(1);

        List<String> styleIds =
                registry.byCheckType(CheckType.STYLE).stream().map(b -> b.descriptor().id()).toList();
        assertThat(styleIds)
                .contains("style.repeats", "style.long-sentences", "style.stamps");
    }
}