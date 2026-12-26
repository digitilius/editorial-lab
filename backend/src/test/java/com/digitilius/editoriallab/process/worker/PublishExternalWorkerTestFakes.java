// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.worker;

import com.digitilius.editoriallab.sources.url.PermissivePublicAddressPolicy;
import com.digitilius.editoriallab.sources.url.PublicAddressPolicy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
public class PublishExternalWorkerTestFakes {

    @Bean
    @Primary
    PublicAddressPolicy permissivePublicationAddressPolicy() {
        return new PermissivePublicAddressPolicy();
    }
}