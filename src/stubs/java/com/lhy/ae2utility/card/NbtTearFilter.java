package com.lhy.ae2utility.card;

import appeng.api.stacks.AEKey;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/** The items a tear card is for. Compile-only signature of AE2 Utility 1.20.1.3. Never bundled. */
public record NbtTearFilter(List<ResourceLocation> itemIds) {
    public static boolean matchesUnlockExpected(AEKey expected, AEKey returned, NbtTearFilter filter) {
        throw new AssertionError();
    }
}
