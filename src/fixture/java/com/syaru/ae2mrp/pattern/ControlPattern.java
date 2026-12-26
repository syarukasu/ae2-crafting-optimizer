package com.syaru.ae2mrp.pattern;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;

/** AE2 Patterns' composite pattern as a provider lists it: its output, and no input. As in ae2mrp 0.1.3. */
public abstract class ControlPattern implements IPatternDetails {
    private final GenericStack[] outputs;

    protected ControlPattern(GenericStack output) {
        this.outputs = new GenericStack[] {output};
    }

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
        return outputs;
    }
}
