// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.glossary;

import com.digitilius.editoriallab.checks.registry.CheckBlockRegistry;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import com.digitilius.editoriallab.entity.CheckType;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@ExtendWith(AuthenticatedAsAdmin.class)
class Step316GlossaryDictionaryBlockRegistryTest {

    @Autowired
    CheckBlockRegistry registry;

    @Test
    void glossaryDictionaryBlockIsRegistered() {
        Optional<CheckBlock> block = registry.findById("glossary.dictionary");
        assertThat(block).isPresent();
        assertThat(block.get().descriptor().checkType()).isEqualTo(CheckType.GLOSSARY);
        assertThat(block.get().descriptor().autoFixCapable()).isTrue();
        assertThat(block.get().descriptor().version()).isEqualTo(1);
    }
}