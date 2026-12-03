package com.syaru.ae2craftingoptimizer.mekanism;

import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.HashSet;
import java.util.Set;

/** Certifies the factory's native direction supplier and its warm, callback-free read. */
public final class MekanismFactoryFacingOwnership {
    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
    private static final String FACTORY = "mekanism.common.tile.factory.TileEntityFactory";
    private static final String TILE = "mekanism.common.tile.base.TileEntityMekanism";
    private static final String HELPER = "mekanism.common.capabilities.holder.slot.InventorySlotHelper";

    private MekanismFactoryFacingOwnership() {}

    public static boolean factoryClassMatches() {
        return matches("mekanism", FACTORY, "c7ac558835429bece5997218b8daae1ee72c34a690c1c882e6c78f11f5c21d76")
                && matches("mekanism", HELPER, "bae2e4c347ed858659dddd97f73c7471d3b11b18abb8f1bf4de9ac3094b036a8");
    }

    public static boolean verified() {
        return Owners.VERIFIED;
    }

    private static final class Owners {
        static final boolean VERIFIED = verify();

        private static boolean verify() {
            if (!factoryClassMatches() || !ScopedTransformOwners.matchesPhysical(HELPER, Set.of(), Set.of())) return false;
            var factoryMixin = Set.of(ACO + "MekanismNativeSlotFactoryMixin");
            var factory = new HashSet<>(factoryMixin);
            allow(factory, "evolvedmekanism", "evolvedmekanism.mixins.json:tiles.TileEntityFactoryMixin",
                    "fr.iglee42.evolvedmekanism.mixins.tiles.TileEntityFactoryMixin",
                    "82c007442a05ac775ea2f42fad7554ff0d34786d32213f8fb8184ce8b4ce54f3");
            allow(factory, "mekanism_optimizer", "mekanism_optimizer.mixins.json:TileEntityFactoryMixin",
                    "com.mekanismoptimizer.mixin.TileEntityFactoryMixin",
                    "8ff92a7ef512e5805201c4f03f395afea02bc04110d661b1adebb53a5493f1fd");
            if (!ScopedTransformOwners.matchesPhysical(FACTORY, factoryMixin, factory)) return false;

            var receiver = Set.of(ACO + "MekanismNativeSlotReceiverMixin");
            var tile = new HashSet<>(receiver);
            allow(tile, "evolvedmekanism", "evolvedmekanism.mixins.json:tiles.TileEntityMekanismMixin",
                    "fr.iglee42.evolvedmekanism.mixins.tiles.TileEntityMekanismMixin",
                    "1f89b2bef5ed80df73be70a51945116e7e33a04f94cbfc19886e0665220da66b");
            allow(tile, "astral_mekanism", "astral_mekanism.mixins.json:mekanism.blockentity.TileEntityMekanismMixin",
                    "astral_mekanism.mixin.mekanism.blockentity.TileEntityMekanismMixin",
                    "24526a00929a8648426e6b1b4127ec87edead563d7b3881faca71ebce1d4429d");
            allow(tile, "mekanism_empowered", "mekanism_empowered.mixins.json:common.tile.AccessorTileEntityMekanism",
                    "dev.lapis256.mekanism_empowered.mixin.common.tile.AccessorTileEntityMekanism",
                    "9a479d928c4b197608187d7f83fc7b827548cd9709b65a3eab60ac52c8b17ab0");
            allow(tile, "mekanism_empowered", "mekanism_empowered.mixins.json:common.tile.MixinTileEntityMekanism",
                    "dev.lapis256.mekanism_empowered.mixin.common.tile.MixinTileEntityMekanism",
                    "4651d7ca04c22ca8511d95b7c240125abd339087e0a772cdeaa2dc00f9326cbe");
            return ScopedTransformOwners.matchesPhysical(TILE, receiver, tile);
        }
    }

    private static boolean matches(String mod, String type, String digest) {
        return OptionalAddonMixinContracts.matchesClass(mod, type.replace('.', '/') + ".class", digest);
    }

    private static void allow(Set<String> allowed, String mod, String mixin, String type, String digest) {
        if (matches(mod, type, digest)) allowed.add(mixin);
    }
}
