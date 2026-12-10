package com.syaru.ae2craftingoptimizer;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class AcoMixinPlugin implements IMixinConfigPlugin {
    private boolean infinityLayout;

    @Override
    public void onLoad(String mixinPackage) {
        var mods = LoadingModList.get();
        var file = mods == null ? null : mods.getModFileById("extendedae_plus");
        if (file == null) {
            return;
        }
        for (var mod : file.getMods()) {
            if (mod.getModId().equals("extendedae_plus") && mod.getVersion().toString().equals("1.5.5")) {
                infinityLayout = true;
                return;
            }
        }
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return !targetClassName.startsWith("com.extendedae_plus.") || infinityLayout;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public List<String> getMixins() {
        return List.of();
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public void preApply(String targetClassName, ClassNode target, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode target, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
