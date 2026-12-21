package me.ramidzkh.mekae2.ae2;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.tags.TagKey;

/**
 * Compile-only signature of Applied Mekanistics 1.4.3 (see {@link MekanismKey}): every Mekanism key, whatever its
 * form, has this one key type. Never bundled.
 */
public class MekanismKeyType extends AEKeyType {
    public static final AEKeyType TYPE = null;

    private MekanismKeyType() {
        super(null, MekanismKey.class, null);
    }

    @Override
    public AEKey readFromPacket(FriendlyByteBuf input) {
        throw new UnsupportedOperationException();
    }

    @Override
    public AEKey loadKeyFromTag(CompoundTag tag) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Stream<TagKey<?>> getTagNames() {
        throw new UnsupportedOperationException();
    }

    @Override
    public int getAmountPerOperation() {
        throw new UnsupportedOperationException();
    }

    @Override
    public int getAmountPerByte() {
        throw new UnsupportedOperationException();
    }

    @Override
    public int getAmountPerUnit() {
        throw new UnsupportedOperationException();
    }

    @Override
    public String getUnitSymbol() {
        throw new UnsupportedOperationException();
    }
}
