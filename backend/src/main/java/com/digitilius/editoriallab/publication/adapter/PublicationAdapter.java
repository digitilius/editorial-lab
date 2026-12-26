// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.publication.adapter;

/** Channel-specific publication integration; WordPress and future CMS adapters implement this SPI. */
public interface PublicationAdapter {

    /** Stable adapter id stored on {@code PublicationTarget.adapterType} (for example {@code wordpress}). */
    String adapterType();

    PublicationResult publish(PublicationRequest request) throws PublicationAdapterException;
}