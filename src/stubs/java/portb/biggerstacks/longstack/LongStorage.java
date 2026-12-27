package portb.biggerstacks.longstack;

import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

/** Which storages hold more than an int. Compile-only signature of Bigger Stacks Long 1.0.1. Never bundled. */
public final class LongStorage {
    private LongStorage() {
    }

    public static long limit(IItemHandler handler, int slot, ItemStack stack) {
        throw new AssertionError();
    }
}
