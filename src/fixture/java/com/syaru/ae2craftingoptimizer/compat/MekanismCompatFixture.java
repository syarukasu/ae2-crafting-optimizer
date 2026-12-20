package com.syaru.ae2craftingoptimizer.compat;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import mekanism.api.RelativeSide;
import mekanism.api.chemical.gas.IGasTank;
import mekanism.api.chemical.infuse.IInfusionTank;
import mekanism.api.energy.IEnergyContainer;
import mekanism.api.fluid.IExtendedFluidTank;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.component.config.ConfigInfo;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.component.config.slot.ChemicalSlotInfo;
import mekanism.common.tile.component.config.slot.EnergySlotInfo;
import mekanism.common.tile.component.config.slot.FluidSlotInfo;
import mekanism.common.tile.component.config.slot.ISlotInfo;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 3.0.3 Part 1-B and 2-A, and the switches of all three Mekanism features:
 * <ul>
 *   <li>{@code compat.mekanism.tanks}, {@code compat.mekanism.inputCache}, {@code compat.mekanism.machineTick}: on by
 *       default ({@code auto}), each one off alone with {@code false}, the input answers and their flush only together,
 *       {@code mekanism=false} off for all, the tank read only with Applied Mekanistics and Mekanism installed;</li>
 *   <li>factory input answers: kept only for a plain stack (no tag, not empty), per class, factory type, item and
 *       count; a clear of Mekanism's recipe caches (a reload) voids every answer, also one asked before it and answered
 *       after; bounded; without the flush hook (as here, no mixin applied) nothing is kept;</li>
 *   <li>an ejection is idle only when Mekanism's own gathering of output tanks would emit nothing (random
 *       configurations of output data types, sides and gas, infusion, fluid and energy slot infos), and idle whenever
 *       every output data type has sides and every tank of it is empty.</li>
 * </ul>
 * The factory recipe sharing of Part 2-B is not built (see the 3.0.3 README): nothing here stands for it.
 */
public final class MekanismCompatFixture {
    private static final List<String> FEATURES = List.of("MekTanksMixin", "MekInputCacheMixin", "MekRecipeFlushMixin",
            "MekEjectorMixin");

    private MekanismCompatFixture() {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        markBootstrapped();
        switches();
        answers();
        int idle = ejection(new Random(Long.getLong("aco.bigSeed", 20_261_220L)));
        System.out.println("Mekanism compat fixture passed (three switches, on by default and off alone; input answers "
                + "plain stacks only, voided by a reload, nothing kept without the flush hook; " + idle
                + " idle ejections of 20000, each emitting nothing in Mekanism's own gathering)");
    }

    private static void switches() throws Exception {
        Path config = Files.createTempFile("aco-mekanism", ".properties");
        try {
            Map<String, String> both = Map.of("mekanism", "10.4.16.80", "appmek", "1.4.3");
            for (String mixin : FEATURES) {
                check(CompatOptions.read(config, both).disabled(mixin).isEmpty(), mixin + " on by default");
            }
            check(!CompatOptions.read(config, Map.of("mekanism", "10.4.16.80")).disabled("MekTanksMixin").isEmpty(),
                    "the tank read needs Applied Mekanistics");
            check(!CompatOptions.read(config, Map.of("appmek", "1.4.3")).disabled("MekTanksMixin").isEmpty(),
                    "the tank read needs Mekanism");
            offAlone(config, both, "compat.mekanism.tanks=false\n", Set.of("MekTanksMixin"));
            offAlone(config, both, "compat.mekanism.inputCache=false\n", Set.of("MekInputCacheMixin",
                    "MekRecipeFlushMixin"));
            offAlone(config, both, "compat.mekanism.machineTick=false\n", Set.of("MekEjectorMixin"));
            offAlone(config, both, "MekRecipeFlushMixin=false\n", Set.of("MekInputCacheMixin", "MekRecipeFlushMixin"));
            offAlone(config, both, "MekInputCacheMixin=false\n", Set.of("MekInputCacheMixin", "MekRecipeFlushMixin"));
            offAlone(config, both, "mekanism=false\n", Set.copyOf(FEATURES));
            offAlone(config, both, "compat.mekanism.tanks=auto\ncompat.mekanism.inputCache=true\n", Set.of());
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static void offAlone(Path config, Map<String, String> mods, String settings, Set<String> off)
            throws Exception {
        Files.writeString(config, settings);
        CompatOptions options = CompatOptions.read(config, mods);
        for (String mixin : FEATURES) {
            check(options.disabled(mixin).isEmpty() != off.contains(mixin), settings.trim() + ": " + mixin
                    + (off.contains(mixin) ? " off" : " on") + " (" + options.disabled(mixin) + ")");
        }
    }

    private static void answers() {
        check(!AnswerTable.plain(ItemStack.EMPTY), "an empty stack is asked every time");
        ItemStack tagged = new ItemStack(Items.IRON_INGOT, 3);
        tagged.getOrCreateTag().putString("stamp", "ink");
        check(!AnswerTable.plain(tagged), "a tagged stack is asked every time");
        check(AnswerTable.plain(new ItemStack(Items.IRON_INGOT, 3)), "a plain stack may be kept");
        long key = AnswerTable.key(3, 77, 5);
        check(key != AnswerTable.key(3, 77, 6) && key != AnswerTable.key(3, 78, 5) && key != AnswerTable.key(4, 77, 5),
                "class and type, item and count each part of the key");
        check(AnswerTable.key(64, 1, 1) == AnswerTable.NONE && AnswerTable.key(1, 1 << 26, 1) == AnswerTable.NONE
                && AnswerTable.key(1, -1, 1) == AnswerTable.NONE && AnswerTable.key(1, 1, 0) == AnswerTable.NONE,
                "outside the key's range: not kept");
        AnswerTable table = new AnswerTable();
        check(table.get(key) == AnswerTable.UNKNOWN, "nothing known at first");
        table.keep(key, (byte) 1);
        check(table.get(key) == 1, "an answer is used until a clear");
        table.expire();
        check(table.get(key) == AnswerTable.UNKNOWN, "a reload voids every answer");
        table.expire();
        table.keep(key, (byte) 0);
        check(table.get(key) == AnswerTable.UNKNOWN, "an answer to a question asked before a clear is not kept");
        table.keep(key, (byte) 0);
        check(table.get(key) == 0, "asked and answered in one generation: kept");
        for (int i = 1; i <= AnswerTable.LIMIT; i++) {
            table.get(AnswerTable.key(1, i, 1));
            table.keep(AnswerTable.key(1, i, 1), (byte) 1);
        }
        check(table.size() <= AnswerTable.LIMIT, "bounded: " + table.size());
        check(FactoryInputs.known(new Object(), new ItemStack(Items.IRON_INGOT, 3)) == FactoryInputs.UNKNOWN,
                "not a factory: asked every time");
    }

    /** Random configurations: idle never where Mekanism's gathering would emit, idle where nothing can be emitted. */
    private static int ejection(Random random) {
        int idle = 0;
        TransmissionType[] types = {TransmissionType.GAS, TransmissionType.INFUSION, TransmissionType.FLUID,
            TransmissionType.ENERGY};
        for (int c = 0; c < 20_000; c++) {
            ConfigInfo info = new ConfigInfo(() -> Direction.NORTH);
            boolean sided = random.nextBoolean();
            for (DataType data : DataType.values()) {
                if (data != DataType.NONE && random.nextInt(3) == 0) {
                    info.addSlotInfo(data, slot(random));
                    if (sided || random.nextBoolean()) {
                        info.setDataType(data, RelativeSide.values()[random.nextInt(RelativeSide.values().length)]);
                    }
                }
            }
            TransmissionType type = types[random.nextInt(types.length)];
            boolean skipped = EjectorIdle.idle(type, info);
            check(!skipped || !emits(type, info), "idle only when Mekanism would emit nothing (case " + c + ")");
            idle += skipped ? 1 : 0;
        }
        check(EjectorIdle.idle(TransmissionType.GAS, new ConfigInfo(() -> Direction.NORTH)), "no slot info: idle");
        check(idle > 0, "some ejections are idle");
        return idle;
    }

    /** {@code TileComponentEjector.eject}'s gathering: whether any tank or container would be emitted. */
    private static boolean emits(TransmissionType type, ConfigInfo info) {
        for (DataType data : info.getSupportedDataTypes()) {
            ISlotInfo slot = data.canOutput() ? info.getSlotInfo(data) : null;
            if (slot != null && !info.getSidesForData(data).isEmpty() && full(type, slot)) {
                return true;
            }
        }
        return false;
    }

    private static boolean full(TransmissionType type, ISlotInfo slot) {
        if (type.isChemical() && slot instanceof ChemicalSlotInfo<?, ?, ?> chemical) {
            return chemical.getTanks().stream().anyMatch(tank -> !tank.isEmpty());
        }
        if (type == TransmissionType.FLUID && slot instanceof FluidSlotInfo fluid) {
            return fluid.getTanks().stream().anyMatch(tank -> !tank.isEmpty());
        }
        return type == TransmissionType.ENERGY && slot instanceof EnergySlotInfo energy
                && energy.getContainers().stream().anyMatch(container -> !container.isEmpty());
    }

    private static ISlotInfo slot(Random random) {
        int count = 1 + random.nextInt(3);
        return switch (random.nextInt(4)) {
            case 0 -> new ChemicalSlotInfo.GasSlotInfo(true, true, tanks(IGasTank.class, count, random));
            case 1 -> new ChemicalSlotInfo.InfusionSlotInfo(true, true, tanks(IInfusionTank.class, count, random));
            case 2 -> new FluidSlotInfo(true, true, tanks(IExtendedFluidTank.class, count, random));
            default -> new EnergySlotInfo(true, true, tanks(IEnergyContainer.class, count, random));
        };
    }

    /** Tanks that answer only whether they are empty (most of them empty). */
    private static <T> List<T> tanks(Class<T> type, int count, Random random) {
        List<T> tanks = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            boolean empty = random.nextInt(4) != 0;
            tanks.add(type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method,
                    arguments) -> switch (method.getName()) {
                        case "isEmpty" -> empty;
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == arguments[0];
                        default -> throw new UnsupportedOperationException(method.getName());
                    })));
        }
        return tanks;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void markBootstrapped() throws ReflectiveOperationException {
        java.lang.reflect.Field flag = net.minecraft.server.Bootstrap.class.getDeclaredField("isBootstrapped");
        flag.setAccessible(true);
        flag.setBoolean(null, true);
        Class.forName("net.minecraft.core.registries.BuiltInRegistries");
    }
}
