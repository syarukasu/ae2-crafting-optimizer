package com.lhy.ae2utility.integration.ae2;

import net.minecraft.world.item.ItemStack;

/** A pattern provider that may hold an NBT tear card. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
public interface NbtTearLogicAccess {
    ItemStack ae2utility$getEffectiveTearCardStack();
}
