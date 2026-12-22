// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.chat;

import com.digitilius.editoriallab.llm.LlmStream;
import org.springframework.lang.Nullable;
import reactor.core.Disposable;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

public final class ActiveChatGeneration {

    private final UUID agentMessageId;
    private final UUID initiatorUserId;
    private final UUID membershipId;
    private final AtomicInteger seq = new AtomicInteger(0);
    private volatile @Nullable LlmStream stream;
    private volatile @Nullable Disposable tokenSubscription;

    public ActiveChatGeneration(UUID agentMessageId, UUID initiatorUserId, UUID membershipId) {
        this.agentMessageId = agentMessageId;
        this.initiatorUserId = initiatorUserId;
        this.membershipId = membershipId;
    }

    public UUID agentMessageId() {
        return agentMessageId;
    }

    public UUID initiatorUserId() {
        return initiatorUserId;
    }

    public UUID membershipId() {
        return membershipId;
    }

    public AtomicInteger seq() {
        return seq;
    }

    public @Nullable LlmStream stream() {
        return stream;
    }

    public void attachStream(LlmStream stream) {
        this.stream = stream;
    }

    public @Nullable Disposable tokenSubscription() {
        return tokenSubscription;
    }

    public void setTokenSubscription(@Nullable Disposable tokenSubscription) {
        this.tokenSubscription = tokenSubscription;
    }
}