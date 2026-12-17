package com.syaru.ae2craftingoptimizer.compat;

import org.objectweb.asm.Opcodes;

/**
 * AE2's own classes that more than one add-on integration relies on (see {@link ClassShape}). Only AE2's members are
 * named: {@code AEBaseBlockEntity.saveChanges} also marks the chunk through Minecraft members, whose names differ
 * between a production jar (SRG) and a development jar, so the check stops at AE2's own queue.
 */
final class AeShapes {
    private static final String BLOCK_ENTITY = "appeng/blockentity/AEBaseBlockEntity";
    private static final String PROCESSING = "appeng/crafting/pattern/AEProcessingPattern";
    private static final String DETAILS = "appeng/api/crafting/IPatternDetails";
    private static final String PUSH_INPUTS = "([Lappeng/api/stacks/KeyCounter;L" + DETAILS + "$PatternInputSink;)V";
    private static final Need SINKS = Need.calls(DETAILS + "$PatternInputSink", "pushInput", null);

    /** One save per tick: queued once while {@code setChangedQueued} is clear, which the queued save clears. */
    static final ClassShape SAVE_ONCE = new ClassShape(BLOCK_ENTITY)
            .field("setChangedQueued", "Z")
            .method("saveChanges", "()V", Need.before(Need.reads(BLOCK_ENTITY, "setChangedQueued"),
                    Need.calls("appeng/hooks/ticking/TickHandler", "addCallable", null)),
                    Need.stores("setChangedQueued", Opcodes.ICONST_1))
            .any("clears setChangedQueued", Need.stores("setChangedQueued", Opcodes.ICONST_0));
    /** A processing pattern's inputs go to the sink key by key, each row's whole amount. */
    static final ClassShape PROCESSING_PUSH = new ClassShape(PROCESSING)
            .method("pushInputsToExternalInventory", PUSH_INPUTS, SINKS,
                    Need.calls("appeng/api/stacks/KeyCounter", "remove", null))
            .method("getInputs", "()[L" + DETAILS + "$IInput;")
            .absent("supportsPushInputsToExternalInventory", "()Z");
    static final ClassShape DETAILS_PUSH = new ClassShape(DETAILS)
            .method("pushInputsToExternalInventory", PUSH_INPUTS, SINKS)
            .method("supportsPushInputsToExternalInventory", "()Z", Need.constant());

    private AeShapes() {
    }
}
