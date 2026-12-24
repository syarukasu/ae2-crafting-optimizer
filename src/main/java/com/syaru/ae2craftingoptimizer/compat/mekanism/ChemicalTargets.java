package com.syaru.ae2craftingoptimizer.compat.mekanism;

import com.syaru.ae2craftingoptimizer.runtime.ExtraTanks;
import com.syaru.ae2craftingoptimizer.runtime.TankSources;
import me.ramidzkh.mekae2.ae2.MekanismKey;
import net.minecraftforge.fml.ModList;

/**
 * Installs the chemical tanks ({@link FormTanks} over {@link MekanismForms}) as the targets' extra tanks
 * ({@link TankSources}) when Mekanism and Applied Mekanistics are loaded. The views are made only once
 * {@code MekTanksMixin} applied (its structural checks passed and {@code compat.mekanism.tanks} is on), checked once at
 * the first view; until then and otherwise no class of either mod is loaded.
 */
public final class ChemicalTargets {
    private ChemicalTargets() {
    }

    /** At mod construction: installs the factory when both mods are loaded. */
    public static void install() {
        ModList mods = ModList.get();
        if (mods != null && mods.isLoaded("mekanism") && mods.isLoaded("appmek")) {
            TankSources.install(ChemicalTargets::create);
        }
    }

    static ExtraTanks create() {
        return Checked.ON ? new FormTanks(new MekanismForms()) : null;
    }

    /** Whether the key class carries the mixin's sign, read once. */
    private static final class Checked {
        static final boolean ON = marked();

        private Checked() {
        }

        private static boolean marked() {
            try {
                return Keys.class.isAssignableFrom(MekanismKey.class);
            } catch (NoClassDefFoundError | NoSuchFieldError incompatible) {
                return false;
            }
        }
    }

    /**
     * Added to Applied Mekanistics' key by {@code MekTanksMixin} once its structural checks pass and
     * {@code compat.mekanism.tanks} is on: the sign {@link ChemicalTargets} reads before it reads chemical tanks.
     */
    public interface Keys {
    }
}
