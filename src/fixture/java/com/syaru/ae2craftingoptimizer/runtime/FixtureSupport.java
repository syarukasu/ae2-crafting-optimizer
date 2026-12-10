package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Shared helpers of the plain-JVM fixtures: assertions and keys without any game registry. */
final class FixtureSupport {
    private FixtureSupport() {
    }

    static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    static Map<AEKey, Long> snapshot(KeyCounter counter) {
        Map<AEKey, Long> result = new HashMap<>();
        for (Object2LongMap.Entry<AEKey> entry : counter) {
            if (entry.getLongValue() != 0) {
                result.put(entry.getKey(), entry.getLongValue());
            }
        }
        return result;
    }

    /** A key type with the given amount per operation (items 1, fluids 1000). */
    static AEKeyType type(String name, int amountPerOperation) {
        return new FixtureKeyType(name, amountPerOperation);
    }

    private static final class FixtureKeyType extends AEKeyType {
        private final int amountPerOperation;

        FixtureKeyType(String name, int amountPerOperation) {
            super(ResourceLocation.tryBuild("aco_fixture", name), Key.class, Component.literal(name));
            this.amountPerOperation = amountPerOperation;
        }

        @Override
        public int getAmountPerOperation() {
            return amountPerOperation;
        }

        @Override
        public MapCodec<? extends AEKey> codec() {
            throw new AssertionError("fixture keys are never serialized");
        }

        @Override
        public AEKey readFromPacket(RegistryFriendlyByteBuf input) {
            throw new AssertionError("fixture key types are never serialized");
        }

        @Override
        public AEKey loadKeyFromTag(HolderLookup.Provider registries, CompoundTag tag) {
            throw new AssertionError("fixture key types are never serialized");
        }
    }

    /** A key with identity semantics; anything beyond identity and type fails the fixture. */
    static final class Key extends AEKey {
        private final String name;
        private final AEKeyType type;

        Key(String name) {
            this(name, null);
        }

        Key(String name, AEKeyType type) {
            this.name = name;
            this.type = type;
        }

        @Override
        public Object getPrimaryKey() {
            return this;
        }

        @Override
        public boolean hasComponents() {
            return false;
        }

        @Override
        public AEKey dropSecondary() {
            return this;
        }

        @Override
        public AEKeyType getType() {
            if (type == null) {
                throw unexpected();
            }
            return type;
        }

        @Override
        public CompoundTag toTag(HolderLookup.Provider registries) {
            throw unexpected();
        }

        @Override
        public ResourceLocation getId() {
            throw unexpected();
        }

        @Override
        public void writeToPacket(RegistryFriendlyByteBuf buffer) {
            throw unexpected();
        }

        @Override
        protected Component computeDisplayName() {
            throw unexpected();
        }

        @Override
        public void addDrops(long amount, List<ItemStack> drops, Level level, BlockPos pos) {
            throw unexpected();
        }

        @Override
        public String toString() {
            return name;
        }

        private AssertionError unexpected() {
            return new AssertionError("fixture key " + name + " supports identity and type only");
        }
    }

    /**
     * Lets vanilla registries be created without running {@code Bootstrap.bootStrap()}, which needs the
     * Forge event bus transformer. Mekanism's side-config enums reach {@code DyeColor} and so
     * {@code BuiltInRegistries}; nothing here registers or reads registry contents.
     */
    static void markBootstrapped() {
        try {
            java.lang.reflect.Field flag = net.minecraft.server.Bootstrap.class.getDeclaredField("isBootstrapped");
            flag.setAccessible(true);
            flag.setBoolean(null, true);
            Class.forName("net.minecraft.core.registries.BuiltInRegistries");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
