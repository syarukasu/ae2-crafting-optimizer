package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.FactoryMaterialProgram;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import mekanism.api.recipes.MekanismRecipe;
import mekanism.common.recipe.lookup.cache.type.BaseInputCache;
import mekanism.common.recipe.lookup.cache.type.ItemInputCache;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(value = BaseInputCache.class, remap = false)
public abstract class FactoryRegularMaterialWriteMixin implements FactoryMaterialProgram.Ordinary {
    @Shadow @Final private Map<?, ?> inputCache;
    @Shadow protected abstract MekanismRecipe findFirstRecipe(Collection<MekanismRecipe> bucket, Predicate<MekanismRecipe> predicate);
    @Override public boolean aco$hasCanonicalOrdinaryTable() { return inputCache.getClass() == java.util.HashMap.class; }
    @Override public boolean aco$lookupOrdinaryItem(Item key) { return inputCache.containsKey(key); }
    @Override @SuppressWarnings("unchecked")
    public MekanismRecipe aco$findOrdinaryRecipe(Item key, Predicate<MekanismRecipe> predicate) {
        return findFirstRecipe((Collection<MekanismRecipe>) inputCache.get(key), predicate);
    }
    @Override public MekanismRecipe aco$searchOriginalBucket(Collection<MekanismRecipe> bucket, Predicate<MekanismRecipe> predicate) {
        return findFirstRecipe(bucket, predicate);
    }

    @Unique private FactoryMaterialProgram aco$materialWriter() {
        return ((Object) this).getClass() == ItemInputCache.class && (Object) this instanceof FactoryMaterialProgram.Source source
                ? source.aco$factoryProgram() : null;
    }
    @Inject(method = "addInputCache(Ljava/lang/Object;Lmekanism/api/recipes/MekanismRecipe;)V",
            at = @At("HEAD"), require = 1)
    private void aco$beginRegular(Object key, MekanismRecipe recipe, CallbackInfo ci) {
        var p = aco$materialWriter();
        if (p != null) p.begin(FactoryMaterialProgram.dedicatedServerThread());
    }
    @Redirect(method = "addInputCache(Ljava/lang/Object;Lmekanism/api/recipes/MekanismRecipe;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Set;add(Ljava/lang/Object;)Z"), require = 1, allow = 1)
    private boolean aco$regularPublished(Set<Object> bucket, Object value, Object key, MekanismRecipe recipe) {
        var p = aco$materialWriter();
        if (p != null) p.recordRegular(key, bucket);
        return bucket.add(value);
    }
    @Inject(method = "addInputCache(Ljava/lang/Object;Lmekanism/api/recipes/MekanismRecipe;)V",
            at = @At("RETURN"), require = 1)
    private void aco$endRegular(Object key, MekanismRecipe recipe, CallbackInfo ci) {
        var p = aco$materialWriter();
        if (p != null) p.end();
    }
    @Inject(method = "clear()V", at = @At("HEAD"), require = 1)
    private void aco$clearRegular(CallbackInfo ci) {
        var p = aco$materialWriter();
        if (p != null) p.clearRegular(FactoryMaterialProgram.dedicatedServerThread());
    }
}
