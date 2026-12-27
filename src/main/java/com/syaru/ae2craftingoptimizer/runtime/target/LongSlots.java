package com.syaru.ae2craftingoptimizer.runtime.target;

import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

/**
 * Item slots that hold more of an item than the platform's item handler can say, whose counts are ints, as an optional
 * integration knows them ({@link Source}). The core never names the integration's types.
 */
public interface LongSlots {
    /** The answer for a slot the integration does not know: what the handler says stands. */
    long UNKNOWN = -1L;

    /**
     * How much more of {@code offer}'s item slot {@code slot} of {@code handler}, empty or with that item in it, takes now;
     * negative ({@link #UNKNOWN}) for any slot that holds no more than the handler says, or that cannot be read.
     */
    long room(IItemHandler handler, int slot, ItemStack offer);

    /**
     * Where {@link ForgeSlots} asks: nobody until an optional integration installs itself at mod construction (only when its
     * mod is there, so the core loads none of its classes).
     */
    final class Source {
        private static volatile LongSlots installed;

        private Source() {
        }

        /** Installs the integration; the last one wins, null for none. */
        public static void install(LongSlots slots) {
            installed = slots;
        }

        /** The integration, or null. */
        static LongSlots get() {
            return installed;
        }
    }
}
