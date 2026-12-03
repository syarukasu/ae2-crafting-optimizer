package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.OrderedRecipeOwners;
import com.syaru.ae2craftingoptimizer.mekanism.MachineRecipeHashes;

import com.syaru.ae2craftingoptimizer.mekanism.FactoryMaterialProgram;
import java.util.Collection;
import java.util.HashMap;
import mekanism.common.recipe.lookup.cache.type.IInputCache;
import net.minecraft.world.item.Item;
import java.util.Map;
import java.util.function.Predicate;
import mekanism.api.recipes.MekanismRecipe;
import mekanism.common.recipe.lookup.cache.type.ItemInputCache;
import mekanism.common.recipe.lookup.cache.type.NBTSensitiveInputCache;
import net.minecraft.world.item.ItemStack;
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
@Mixin(value = NBTSensitiveInputCache.class, remap = false)
public abstract class OrderedRecipeCacheMixin implements FactoryMaterialProgram.Source {
    @Unique private FactoryMaterialProgram aco$factoryProgram;

    @Inject(method = "<init>()V", at = @At("RETURN"), require = 1)
    private void aco$initializeFactoryProgram(CallbackInfo ignored) {
        // Mixin 0.8.5 cannot merge a field initializer with jumps into the target constructor.
        if (((Object) this).getClass() == ItemInputCache.class) {
            aco$factoryProgram = new FactoryMaterialProgram();
        }
    }

    @Override public FactoryMaterialProgram aco$factoryProgram() { return aco$factoryProgram; }

    @Inject(method = "addNbtInputCache(Ljava/lang/Object;Lmekanism/api/recipes/MekanismRecipe;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Set;add(Ljava/lang/Object;)Z"), require = 1, allow = 1)
    private void aco$strictFactoryWrite(Object key, MekanismRecipe recipe, CallbackInfo ignored) {
        if (aco$factoryProgram != null) aco$factoryProgram.recordStrict(key, OrderedRecipeOwners.hashReadable());
    }
    @Inject(method = "addNbtInputCache(Ljava/lang/Object;Lmekanism/api/recipes/MekanismRecipe;)V",
            at = @At("RETURN"), require = 1)
    private void aco$strictFactoryDone(Object key, MekanismRecipe recipe, CallbackInfo ignored) {
        if (aco$factoryProgram != null) aco$factoryProgram.end();
    }
    @Inject(method = "clear()V", at = @At("RETURN"), require = 1)
    private void aco$strictFactoryClear(CallbackInfo ignored) {
        if (aco$factoryProgram != null) aco$factoryProgram.clearedStrict();
    }

    @Override @SuppressWarnings({"unchecked","rawtypes"})
    public boolean aco$containsFactoryStack(ItemStack stack) {
        IInputCache nativeCache = (IInputCache) (Object) this;
        if (!((Object) this instanceof FactoryMaterialProgram.Ordinary base)
                || !base.aco$hasCanonicalOrdinaryTable() || nbtInputCache.getClass() != HashMap.class
                || !aco$hashes.canDefer(nbtInputCache)) return nativeCache.contains(stack);
        Item material = stack.getItem();
        int hash = material.hashCode();
        boolean tagged = stack.hasTag();
        if (tagged) hash = 31 * hash + stack.getTag().hashCode();

        var row = tagged ? null : aco$factoryProgram.proof(material, hash);
        if (row == null && !aco$hashes.isDefinitelyAbsent(nbtInputCache, hash)
                && nbtInputCache.containsKey(HashedItemInvoker.aco$create(stack, hash))) return true;
        Item current = stack.getItem();
        // An accessor can reenter and change tables or the stack; resume at the ordinary lookup.
        if (current == material && row != null && aco$factoryProgram.proof(material, hash) == row) return true;
        return base.aco$lookupOrdinaryItem(current);
    }

    @Override @SuppressWarnings({"unchecked","rawtypes"})
    public MekanismRecipe aco$findFactoryStack(ItemStack stack, Predicate<MekanismRecipe> accept) {
        IInputCache nativeCache = (IInputCache) (Object) this;
        if (!((Object) this instanceof FactoryMaterialProgram.Ordinary base)
                || !base.aco$hasCanonicalOrdinaryTable() || nbtInputCache.getClass() != HashMap.class
                || !aco$hashes.canDefer(nbtInputCache)) return nativeCache.findFirstRecipe(stack, accept);
        Item material = stack.getItem();
        int hash = material.hashCode();
        boolean tagged = stack.hasTag();
        if (tagged) hash = 31 * hash + stack.getTag().hashCode();

        var row = tagged ? null : aco$factoryProgram.proof(material, hash);
        if (row == null && !aco$hashes.isDefinitelyAbsent(nbtInputCache, hash)) {
            var strict = (Collection<MekanismRecipe>) nbtInputCache.get(HashedItemInvoker.aco$create(stack, hash));
            MekanismRecipe match = base.aco$searchOriginalBucket(strict, accept);
            if (match != null) return match;
        }
        Item current = stack.getItem();
        if (current == material && row != null && aco$factoryProgram.proof(material, hash) == row) return row.first(accept);
        return base.aco$findOrdinaryRecipe(current, accept);
    }

    @Shadow
    @Final
    private Map<?, ?> nbtInputCache;

    @Shadow
    protected abstract Object createNbtKey(Object input);

    @Unique
    private final MachineRecipeHashes aco$hashes =
            new MachineRecipeHashes();

    @Inject(
            method = "addNbtInputCache(Ljava/lang/Object;Lmekanism/api/recipes/MekanismRecipe;)V",
            at = @At("HEAD"),
            require = 1
    )
    private void aco$onRegister(Object key, MekanismRecipe recipe, CallbackInfo ci) {
        var program = this.aco$factoryProgram;
        if (program != null) {
            program.begin(FactoryMaterialProgram.dedicatedServerThread());
            this.aco$hashes.recordRegister(key, this.nbtInputCache);
        }
    }

    @Redirect(
            method = {
                    "contains(Ljava/lang/Object;)Z",
                    "contains(Ljava/lang/Object;Ljava/util/function/Predicate;)Z",
                    "findFirstRecipe(Ljava/lang/Object;Ljava/util/function/Predicate;)Lmekanism/api/recipes/MekanismRecipe;"
            },
            at = @At(
                    value = "INVOKE",
                    target = "Lmekanism/common/recipe/lookup/cache/type/NBTSensitiveInputCache;createNbtKey(Ljava/lang/Object;)Ljava/lang/Object;"
            ),
            require = 3,
            allow = 3
    )
    private Object aco$deferKey(NBTSensitiveInputCache<?, ?, ?, ?, ?> self, Object input) {
        if (((Object) this).getClass() == ItemInputCache.class
                && OrderedExecutionFeatures.crafting()
                && OrderedRecipeOwners.ready()
                && input instanceof ItemStack
                && this.aco$hashes.canDefer(this.nbtInputCache)) {
            return MachineRecipeHashes.DEFERRED_KEY;
        }
        return this.createNbtKey(input);
    }

    @Redirect(
            method = "contains(Ljava/lang/Object;)Z",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;containsKey(Ljava/lang/Object;)Z"),
            require = 1,
            allow = 1
    )
    private boolean aco$containsKey(Map<?, ?> map, Object key, Object input) {
        if (((Object) this).getClass() != ItemInputCache.class || key != MachineRecipeHashes.DEFERRED_KEY) {
            return map.containsKey(key);
        }
        if (this.aco$hashes == null || !OrderedExecutionFeatures.crafting() || !OrderedRecipeOwners.ready()
                || !this.aco$hashes.canDefer(map)) {
            return map.containsKey(this.createNbtKey(input));
        }
        ItemStack stack = (ItemStack) input;
        int h = MachineRecipeHashes.hashItemStack(stack);
        if (this.aco$hashes.isDefinitelyAbsent(map, h)) {
            return false;
        }
        return map.containsKey(HashedItemInvoker.aco$create(stack, h));
    }

    @Redirect(
            method = {
                    "contains(Ljava/lang/Object;Ljava/util/function/Predicate;)Z",
                    "findFirstRecipe(Ljava/lang/Object;Ljava/util/function/Predicate;)Lmekanism/api/recipes/MekanismRecipe;"
            },
            at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"),
            require = 2,
            allow = 2
    )
    private Object aco$get(Map<?, ?> map, Object key, Object input, Predicate<?> predicate) {
        if (((Object) this).getClass() != ItemInputCache.class || key != MachineRecipeHashes.DEFERRED_KEY) {
            return map.get(key);
        }
        if (this.aco$hashes == null || !OrderedExecutionFeatures.crafting() || !OrderedRecipeOwners.ready()
                || !this.aco$hashes.canDefer(map)) {
            return map.get(this.createNbtKey(input));
        }
        ItemStack stack = (ItemStack) input;
        int h = MachineRecipeHashes.hashItemStack(stack);
        if (this.aco$hashes.isDefinitelyAbsent(map, h)) {
            return null;
        }
        return map.get(HashedItemInvoker.aco$create(stack, h));
    }
}
