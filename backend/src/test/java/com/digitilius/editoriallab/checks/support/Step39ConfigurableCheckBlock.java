// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.checks.support;

import com.digitilius.editoriallab.checks.exception.CheckBlockException;
import com.digitilius.editoriallab.checks.model.BlockDescriptor;
import com.digitilius.editoriallab.checks.model.BlockResult;
import com.digitilius.editoriallab.checks.model.CheckInput;
import com.digitilius.editoriallab.checks.spi.BlockContext;
import com.digitilius.editoriallab.checks.spi.CheckBlock;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

public final class Step39ConfigurableCheckBlock implements CheckBlock {

    private final BlockDescriptor descriptor;
    private final AtomicInteger invocations = new AtomicInteger();
    private volatile Supplier<BlockResult> resultSupplier = () -> new BlockResult(null, null, null);
    private volatile Supplier<CheckBlockException> exceptionSupplier;

    public Step39ConfigurableCheckBlock(BlockDescriptor descriptor) {
        this.descriptor = descriptor;
    }

    @Override
    public BlockDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public BlockResult run(CheckInput input, BlockContext ctx) throws CheckBlockException {
        int count = invocations.incrementAndGet();
        Supplier<CheckBlockException> failure = exceptionSupplier;
        if (failure != null) {
            CheckBlockException ex = failure.get();
            if (ex != null) {
                throw ex;
            }
        }
        return resultSupplier.get();
    }

    public int invocationCount() {
        return invocations.get();
    }

    public void resetInvocations() {
        invocations.set(0);
    }

    public void setResultSupplier(Supplier<BlockResult> resultSupplier) {
        this.resultSupplier = resultSupplier;
    }

    public void setExceptionSupplier(Supplier<CheckBlockException> exceptionSupplier) {
        this.exceptionSupplier = exceptionSupplier;
    }

    public static BlockDescriptor descriptor(
            String id,
            com.digitilius.editoriallab.entity.CheckType checkType,
            com.digitilius.editoriallab.checks.model.BlockScope scope) {
        return descriptor(id, checkType, scope, Set.of());
    }

    public static BlockDescriptor descriptor(
            String id,
            com.digitilius.editoriallab.entity.CheckType checkType,
            com.digitilius.editoriallab.checks.model.BlockScope scope,
            Set<String> promptCodes) {
        return new BlockDescriptor(
                id,
                checkType,
                com.digitilius.editoriallab.checks.model.BlockEngine.DETERMINISTIC,
                scope,
                1,
                promptCodes,
                Duration.ofSeconds(30),
                false);
    }
}