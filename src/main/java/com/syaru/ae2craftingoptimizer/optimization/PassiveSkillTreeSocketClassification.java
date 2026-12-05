package com.syaru.ae2craftingoptimizer.optimization;

import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.Tags;
import net.minecraftforge.registries.ForgeRegistries;

/** Classification for pinned, registered GT tools. Socket values and callbacks remain live. */
public final class PassiveSkillTreeSocketClassification {
    private static final String GT_TOOL = "com.gregtechceu.gtceu.api.item.tool.GTToolItem";
    private static final String GT_SWORD = "com.gregtechceu.gtceu.api.item.tool.GTSwordItem";

    private PassiveSkillTreeSocketClassification() {}

    public interface TagView {
        Category aco$passiveSocketCategory(boolean sword);
    }

    public record Snapshot(Set<? extends TagKey<?>> generation, boolean sword, Category category) {
        public static Snapshot resolve(Snapshot previous, Set<? extends TagKey<?>> current, boolean sword) {
            return previous != null && previous.generation == current && previous.sword == sword
                    ? previous : new Snapshot(current, sword, classify(tag -> current.contains(tag.key.get()), sword));
        }
    }

    public enum Category {
        NONE(null), HELMET("helmet"), CHESTPLATE("chestplate"), LEGGINGS("leggings"), BOOTS("boots"),
        WEAPON("weapon"), SHIELD("shield"), RING("ring"), NECKLACE("necklace");

        private final String configField;

        Category(String category) {
            configField = category == null ? null : "default_" + category + "_sockets";
        }
    }

    public static Holder.Reference<Item> registeredTool(ItemStack stack) {
        var item = stack.getItem();
        if (!isNativeTool(item)) return null;
        return registeredHolder(item, ForgeRegistries.ITEMS.getKey(item));
    }

    public static boolean isRegisteredTool(ItemStack stack, ResourceLocation observedId) {
        var item = stack.getItem();
        return isNativeTool(item) && registeredHolder(item, observedId) != null;
    }

    private static boolean isNativeTool(Item item) {
        return item.getClass().getName().equals(GT_TOOL) || isNativeSword(item) && SwordOwner.VERIFIED;
    }

    public static boolean isNativeSword(Item item) {
        return item.getClass().getName().equals(GT_SWORD);
    }

    private static final class SwordOwner {
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("gtceu",
                GT_SWORD.replace('.', '/') + ".class", "de7b528db741d0ac4eea66d5203b9a7c1d77d5a3d8a56820b2c413eb75beb9fe")
                && ScopedTransformOwners.matchesPhysical(GT_SWORD, Set.of(), Set.of());
    }

    private static Holder.Reference<Item> registeredHolder(Item item, ResourceLocation id) {
        if (id == null || !id.getNamespace().equals("gtceu")) return null;
        var holder = item.builtInRegistryHolder();
        return holder.isBound() && holder.value() == item && holder.key().location().equals(id) ? holder : null;
    }

    public static Integer liveDefaultSockets(Category category) {
        if (category == Category.NONE) return 0;
        var read = SocketConfig.GETTERS[category.ordinal()];
        if (read == null) return null;
        try {
            return (int) read.invokeExact();
        } catch (LinkageError unavailable) {
            return null;
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static Category classify(Predicate<SocketTag> hasTag, boolean sword) {
        // GTToolItem is a DiggerItem; GTSwordItem is a SwordItem. Neither is vanilla armor.
        if (hasTag.test(SocketTag.HELMET)) return Category.HELMET;
        if (hasTag.test(SocketTag.CHESTPLATE)) return Category.CHESTPLATE;
        if (hasTag.test(SocketTag.LEGGINGS)) return Category.LEGGINGS;
        if (hasTag.test(SocketTag.BOOTS)) return Category.BOOTS;
        if (sword || hasTag.test(SocketTag.SWORD) || hasTag.test(SocketTag.AXE)
                || hasTag.test(SocketTag.TRIDENT) || hasTag.test(SocketTag.MELEE_WEAPON)
                || hasTag.test(SocketTag.CROSSBOW) || hasTag.test(SocketTag.BOW)
                || hasTag.test(SocketTag.RANGED_WEAPON)) return Category.WEAPON;
        if (hasTag.test(SocketTag.SHIELD)) return Category.SHIELD;
        if (hasTag.test(SocketTag.RING)) return Category.RING;
        if (hasTag.test(SocketTag.NECKLACE)) return Category.NECKLACE;
        return Category.NONE;
    }

    private enum SocketTag {
        HELMET(() -> Tags.Items.ARMORS_HELMETS), CHESTPLATE(() -> Tags.Items.ARMORS_CHESTPLATES),
        LEGGINGS(() -> Tags.Items.ARMORS_LEGGINGS), BOOTS(() -> Tags.Items.ARMORS_BOOTS),
        SWORD(() -> ItemTags.SWORDS), AXE(() -> ItemTags.AXES), TRIDENT(() -> Tags.Items.TOOLS_TRIDENTS),
        MELEE_WEAPON(() -> SocketTags.MELEE_WEAPON), CROSSBOW(() -> Tags.Items.TOOLS_CROSSBOWS),
        BOW(() -> Tags.Items.TOOLS_BOWS), RANGED_WEAPON(() -> SocketTags.RANGED_WEAPON),
        SHIELD(() -> Tags.Items.TOOLS_SHIELDS), RING(() -> SocketTags.RING), NECKLACE(() -> SocketTags.NECKLACE);

        private final Supplier<TagKey<Item>> key;

        SocketTag(Supplier<TagKey<Item>> key) { this.key = key; }
    }

    private static final class SocketTags {
        private static final TagKey<Item> MELEE_WEAPON = itemTag("skilltree", "melee_weapon");
        private static final TagKey<Item> RANGED_WEAPON = itemTag("skilltree", "ranged_weapon");
        private static final TagKey<Item> RING = itemTag("curios", "ring");
        private static final TagKey<Item> NECKLACE = itemTag("curios", "necklace");

        private static TagKey<Item> itemTag(String namespace, String path) {
            return TagKey.create(Registries.ITEM, new ResourceLocation(namespace, path));
        }
    }

    private static final class SocketConfig {
        private static final MethodHandle[] GETTERS = getters();

        private static MethodHandle[] getters() {
            var categories = Category.values();
            var getters = new MethodHandle[categories.length];
            try {
                var config = Class.forName("daripher.skilltree.config.Config", false,
                        PassiveSkillTreeSocketClassification.class.getClassLoader());
                var lookup = MethodHandles.lookup();
                for (var category : categories) {
                    if (category.configField == null) continue;
                    var field = config.getField(category.configField);
                    if (field.getType() == int.class && Modifier.isStatic(field.getModifiers())) {
                        getters[category.ordinal()] = lookup.unreflectGetter(field);
                    }
                }
            } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
                return new MethodHandle[categories.length];
            }
            return getters;
        }
    }
}
