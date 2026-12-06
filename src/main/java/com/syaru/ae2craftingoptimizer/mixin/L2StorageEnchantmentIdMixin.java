package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.storage.StorageEnchantmentIds;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The pinned helper only compares this ID with the current registry ID; the parsed object never escapes. */
@Pseudo
@Mixin(targets = "dev.xkmc.l2complements.events.EnchUtils", remap = false)
public abstract class L2StorageEnchantmentIdMixin {
    @Redirect(method = "getTagEnchantmentLevel", at = @At(value = "INVOKE",
            target = "Ldev/xkmc/l2complements/events/EnchUtils;getEnchantmentId(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/resources/ResourceLocation;"),
            require = 1, allow = 1)
    private static ResourceLocation aco$readCurrentTagId(CompoundTag current) {
        return StorageEnchantmentIds.parse(current.getString("id"));
    }
}
