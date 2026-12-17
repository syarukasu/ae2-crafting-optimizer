package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;

/** A marker pattern of DAG discovery (several patterns, an emitted key); never planned with. */
final class ManyPatterns implements IPatternDetails {
    @Override
    public AEItemKey getDefinition() {
        return null;
    }

    @Override
    public IInput[] getInputs() {
        return new IInput[0];
    }

    @Override
    public GenericStack[] getOutputs() {
        return new GenericStack[0];
    }
}
