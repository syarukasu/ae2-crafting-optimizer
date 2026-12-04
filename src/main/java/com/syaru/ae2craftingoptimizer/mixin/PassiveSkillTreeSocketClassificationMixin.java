package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.optimization.PassiveSkillTreeSocketClassification;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Pseudo
@Mixin(targets = "daripher.skilltree.item.ItemHelper", remap = false)
public abstract class PassiveSkillTreeSocketClassificationMixin {
    @Inject(method = "hasSockets(Lnet/minecraft/world/item/ItemStack;)Z", at = @At(value = "INVOKE",
            target = "Ldaripher/skilltree/skill/bonus/condition/item/EquipmentCondition;"
                    + "isEquipment(Lnet/minecraft/world/item/ItemStack;)Z"),
            cancellable = true, locals = LocalCapture.CAPTURE_FAILSOFT, require = 0, allow = 1)
    private static void aco$registeredToolIsEquipment(ItemStack stack, CallbackInfoReturnable<Boolean> callback,
            List<? extends String> blacklist, ResourceLocation itemId) {
        // Keep the registry and blacklist checks in hasSockets ahead of this exact-class result.
        if (aco$allowServerClassification()
                && PassiveSkillTreeSocketClassification.isRegisteredTool(stack, itemId)) callback.setReturnValue(true);
    }

    @Inject(method = "getDefaultSockets(Lnet/minecraft/world/item/ItemStack;)I", at = @At("HEAD"),
            cancellable = true, require = 1)
    private static void aco$readCurrentDefaultCategory(ItemStack stack, CallbackInfoReturnable<Integer> callback) {
        if (!aco$allowServerClassification()) return;
        var holder = PassiveSkillTreeSocketClassification.registeredTool(stack);
        if (holder instanceof PassiveSkillTreeSocketClassification.TagView view) {
            var result = PassiveSkillTreeSocketClassification.liveDefaultSockets(view.aco$passiveSocketCategory(
                    PassiveSkillTreeSocketClassification.isNativeSword(holder.value())));
            if (result != null) callback.setReturnValue(result);
        }
    }

    @Unique
    private static boolean aco$allowServerClassification() {
        if (!ACOConfig.enableNativeExecutionQueries()) return false;
        var server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
    }
}
