package me.ramidzkh.mekae2.ae2;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import java.util.List;
import mekanism.api.chemical.ChemicalStack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Compile-only signature of Applied Mekanistics 1.4.3 ({@code AppliedEnergistics/Applied-Mekanistics} tag 1.4.3; the
 * members as {@code javap -p} shows them in its release jar, sha256 e1aafd9c...7d2c). Never bundled.
 */
public class MekanismKey extends AEKey {
    public static final byte GAS = 0;
    public static final byte INFUSION = 1;
    public static final byte PIGMENT = 2;
    public static final byte SLURRY = 3;
    private final ChemicalStack<?> stack;

    private MekanismKey(ChemicalStack<?> stack) {
        this.stack = stack;
    }

    public static MekanismKey of(ChemicalStack<?> stack) {
        throw new UnsupportedOperationException();
    }

    public ChemicalStack<?> getStack() {
        return stack;
    }

    public ChemicalStack<?> withAmount(long amount) {
        throw new UnsupportedOperationException();
    }

    public byte getForm() {
        throw new UnsupportedOperationException();
    }

    @Override
    public AEKeyType getType() {
        throw new UnsupportedOperationException();
    }

    @Override
    public AEKey dropSecondary() {
        throw new UnsupportedOperationException();
    }

    @Override
    public CompoundTag toTag() {
        throw new UnsupportedOperationException();
    }

    @Override
    public Object getPrimaryKey() {
        throw new UnsupportedOperationException();
    }

    @Override
    public ResourceLocation getId() {
        throw new UnsupportedOperationException();
    }

    @Override
    public void writeToPacket(FriendlyByteBuf data) {
        throw new UnsupportedOperationException();
    }

    @Override
    protected Component computeDisplayName() {
        throw new UnsupportedOperationException();
    }

    @Override
    public void addDrops(long amount, List<ItemStack> drops, Level level, BlockPos pos) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean isTagged(TagKey<?> tag) {
        throw new UnsupportedOperationException();
    }

    @Override
    public boolean equals(Object other) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int hashCode() {
        throw new UnsupportedOperationException();
    }

    @Override
    public String toString() {
        throw new UnsupportedOperationException();
    }
}
