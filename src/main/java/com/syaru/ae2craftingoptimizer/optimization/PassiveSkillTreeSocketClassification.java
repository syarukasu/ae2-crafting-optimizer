package com.syaru.ae2craftingoptimizer.optimization;

import java.lang.reflect.Field;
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

/** Classification for the pinned, registered GTToolItem. Socket values and callbacks remain live. */
public final class PassiveSkillTreeSocketClassification {
    private static final String GT_TOOL = "com.gregtechceu.gtceu.api.item.tool.GTToolItem";

    private PassiveSkillTreeSocketClassification() {}

    public interface TagView {
        Category aco$passiveSocketCategory();
    }

    public record Snapshot(Set<? extends TagKey<?>> generation, Category category) {
        public static Snapshot resolve(Snapshot previous, Set<? extends TagKey<?>> current) {
            return previous != null && previous.generation == current
                    ? previous : new Snapshot(current, classify(tag -> current.contains(tag.key.get())));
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
        if (!item.getClass().getName().equals(GT_TOOL)) return null;
        return registeredHolder(item, ForgeRegistries.ITEMS.getKey(item));
    }

    public static boolean isRegisteredTool(ItemStack stack, ResourceLocation observedId) {
        var item = stack.getItem();
        return item.getClass().getName().equals(GT_TOOL) && registeredHolder(item, observedId) != null;
    }

    private static Holder.Reference<Item> registeredHolder(Item item, ResourceLocation id) {
        if (id == null || !id.getNamespace().equals("gtceu")) return null;
        var holder = item.builtInRegistryHolder();
        return holder.isBound() && holder.value() == item && holder.key().location().equals(id) ? holder : null;
    }

    public static Integer liveDefaultSockets(Category category) {
        if (category == Category.NONE) return 0;
        var field = SocketConfig.FIELDS[category.ordinal()];
        if (field == null) return null;
        try {
            return field.getInt(null);
        } catch (IllegalAccessException | LinkageError unavailable) {
            return null;
        }
    }

    private static Category classify(Predicate<SocketTag> hasTag) {
        // The exact GTToolItem is a DiggerItem and none of these vanilla equipment classes.
        if (hasTag.test(SocketTag.HELMET)) return Category.HELMET;
        if (hasTag.test(SocketTag.CHESTPLATE)) return Category.CHESTPLATE;
        if (hasTag.test(SocketTag.LEGGINGS)) return Category.LEGGINGS;
        if (hasTag.test(SocketTag.BOOTS)) return Category.BOOTS;
        if (hasTag.test(SocketTag.SWORD) || hasTag.test(SocketTag.AXE)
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
            return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(namespace, path));
        }
    }

    private static final class SocketConfig {
        private static final Field[] FIELDS = fields();

        private static Field[] fields() {
            var categories = Category.values();
            var fields = new Field[categories.length];
            try {
                var config = Class.forName("daripher.skilltree.config.Config", false,
                        PassiveSkillTreeSocketClassification.class.getClassLoader());
                for (var category : categories) {
                    if (category.configField != null) fields[category.ordinal()] = config.getField(category.configField);
                }
            } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
                return new Field[categories.length];
            }
            return fields;
        }
    }
}
