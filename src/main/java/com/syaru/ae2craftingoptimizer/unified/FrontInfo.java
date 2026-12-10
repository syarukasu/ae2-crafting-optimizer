package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingLink;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * What AE2's {@code ExecutingCraftingJob} keeps beside its tasks and items, for a standard craft that runs
 * as a v3 job: the CPU's side of the crafting link, the player told of the job, the requested output, and
 * the work started per key type for the elapsed-time tracker.
 *
 * @param link the CPU's link (its id is the job's id)
 * @param playerId AE2's player id of the job's owner, or -1
 * @param output the requested output
 * @param startedWork the work started per key type, as AE2's tracker saves it
 */
public record FrontInfo(CraftingLink link, int playerId, GenericStack output, CompoundTag startedWork) {
    static final String TAG = "aco:front";

    CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        CompoundTag linkTag = new CompoundTag();
        link.writeToNBT(linkTag);
        tag.put("link", linkTag);
        tag.putInt("player", playerId);
        tag.put("output", GenericStack.writeTag(registries, output));
        tag.put("started", startedWork.copy());
        return tag;
    }

    /** The info saved in {@code tag}, its link the CPU side of {@code cpu}; null if its output is gone. */
    static FrontInfo load(CompoundTag tag, ICraftingCPU cpu, HolderLookup.Provider registries) {
        GenericStack output = GenericStack.readTag(registries, tag.getCompound("output"));
        if (output == null || !tag.contains("link", Tag.TAG_COMPOUND)) {
            return null;
        }
        return new FrontInfo(new CraftingLink(tag.getCompound("link"), cpu), tag.getInt("player"), output,
                tag.getCompound("started"));
    }
}
