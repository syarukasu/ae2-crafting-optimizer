package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.optimization.SparseProviderInputCopy;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "appeng.api.stacks.VariantCounter$UnorderedVariantMap", remap = false)
public abstract class SparseProviderRecordCopyMixin {
    @Redirect(method = "copy", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/AEKey2LongMap;putAll(Ljava/util/Map;)V"), require = 1, allow = 1)
    private void aco$fillNewGroup(@Coerce Object receiver, Map<AEKey, Long> source) {
        @SuppressWarnings("unchecked")
        var target = (Object2LongMap<AEKey>) receiver;
        if (source instanceof SparseProviderInputCopy.Records rows && receiver.getClass() == source.getClass()
                && SparseProviderInputCopy.active() && rows.aco$copySingletonInputTo(target)) return;
        target.putAll(source);
    }
}
