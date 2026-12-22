// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.writer;

import java.util.UUID;

public final class ActiveWriterDraftJob {

    private final UUID jobId;
    private final UUID initiatorUserId;
    private final UUID initiatorMembershipId;

    public ActiveWriterDraftJob(UUID jobId, UUID initiatorUserId, UUID initiatorMembershipId) {
        this.jobId = jobId;
        this.initiatorUserId = initiatorUserId;
        this.initiatorMembershipId = initiatorMembershipId;
    }

    public UUID jobId() {
        return jobId;
    }

    public UUID initiatorUserId() {
        return initiatorUserId;
    }

    public UUID initiatorMembershipId() {
        return initiatorMembershipId;
    }
}