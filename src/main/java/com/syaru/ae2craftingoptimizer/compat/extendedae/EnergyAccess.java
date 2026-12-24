package com.syaru.ae2craftingoptimizer.compat.extendedae;

/**
 * The optional energy-card bridge walks wrappers by public no-argument methods and one declared field.
 * Remember structural misses only. A present member is always read by the mod itself, so replacing a
 * host, changing cards, disabling a block or throwing during an invocation cannot poison the next read.
 */
public final class EnergyAccess {
    private static final ClassValue<EnergyAccess> SHAPES = new ClassValue<>() {
        @Override
        protected EnergyAccess computeValue(Class<?> type) {
            return new EnergyAccess(type);
        }
    };

    private final boolean upgrades;
    private final boolean blockEntity;
    private final boolean hostMethod;
    private final boolean hostField;

    private EnergyAccess(Class<?> type) {
        upgrades = method(type, "getUpgrades");
        blockEntity = method(type, "getBlockEntity");
        hostMethod = method(type, "getHost");
        hostField = field(type);
    }

    private static boolean method(Class<?> type, String name) {
        try {
            return type.getMethod(name).getParameterCount() == 0;
        } catch (NoSuchMethodException absent) {
            return false;
        } catch (SecurityException | LinkageError unknown) {
            return true;
        }
    }

    private static boolean field(Class<?> type) {
        try {
            return type.getDeclaredField("host").getDeclaringClass() == type;
        } catch (NoSuchFieldException absent) {
            return false;
        } catch (SecurityException | LinkageError unknown) {
            return true;
        }
    }

    public static boolean noUpgrades(Object owner) {
        return owner != null && !SHAPES.get(owner.getClass()).upgrades;
    }

    public static boolean noMethod(Object owner, String name) {
        if (owner == null) {
            return false;
        }
        EnergyAccess info = SHAPES.get(owner.getClass());
        return "getHost".equals(name) && !info.hostMethod || "getBlockEntity".equals(name) && !info.blockEntity;
    }

    public static boolean noField(Object owner, String name) {
        return owner != null && "host".equals(name) && !SHAPES.get(owner.getClass()).hostField;
    }
}
