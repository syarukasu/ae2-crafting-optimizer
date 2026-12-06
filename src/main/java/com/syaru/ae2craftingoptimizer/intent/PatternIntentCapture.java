package com.syaru.ae2craftingoptimizer.intent;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.optimization.PatternPushContext;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

public final class PatternIntentCapture {
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final Map<Class<?>, Field> LOGIC_HOST_FIELDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, HostAccessor> HOST_ACCESSORS = new ConcurrentHashMap<>();

    private PatternIntentCapture() {
    }

    public static void captureSuccessfulPush(
            PatternProviderLogicHost host,
            IPatternDetails pattern,
            KeyCounter[] inputHolder) {
        captureSuccessfulPush(host, pattern, inputHolder, null);
    }

    public static void captureSuccessfulPush(
            PatternProviderLogicHost host,
            IPatternDetails pattern,
            KeyCounter[] inputHolder,
            PatternIntentExtractor descriptions) {
        if (!ACOConfig.capturePatternProviderRecipeIntents() || host == null || pattern == null) {
            return;
        }
        captureSuccessfulPush(host.getBlockEntity(), host.getTargets(), pattern, inputHolder, descriptions);
    }

    public static void captureSuccessfulPushFromLogic(
            Object providerLogic,
            IPatternDetails pattern,
            KeyCounter[] inputHolder) {
        captureSuccessfulPushFromLogic(providerLogic, pattern, inputHolder, null);
    }

    public static void captureSuccessfulPushFromLogic(
            Object providerLogic,
            IPatternDetails pattern,
            KeyCounter[] inputHolder,
            PatternIntentExtractor descriptions) {
        if (!ACOConfig.capturePatternProviderRecipeIntents() || providerLogic == null || pattern == null) {
            return;
        }
        try {
            Field hostField = LOGIC_HOST_FIELDS.computeIfAbsent(providerLogic.getClass(), type -> {
                try {
                    Field f = findField(type, "host");
                    f.setAccessible(true);
                    return f;
                } catch (ReflectiveOperationException ignored) {
                    return null;
                }
            });
            if (hostField == null) {
                return;
            }
            Object host = hostField.get(providerLogic);
            if (host == null) {
                return;
            }
            HostAccessor accessor = HOST_ACCESSORS.computeIfAbsent(host.getClass(), type -> {
                try {
                    Method getBlockEntity = type.getMethod("getBlockEntity");
                    Method getTargets = type.getMethod("getTargets");
                    getBlockEntity.setAccessible(true);
                    getTargets.setAccessible(true);
                    return new HostAccessor(getBlockEntity, getTargets);
                } catch (ReflectiveOperationException ignored) {
                    return HostAccessor.UNSUPPORTED;
                }
            });
            if (accessor == HostAccessor.UNSUPPORTED) {
                return;
            }
            Object provider = accessor.getBlockEntity.invoke(host);
            Object targets = accessor.getTargets.invoke(host);
            if (provider instanceof BlockEntity providerBlockEntity && targets instanceof Collection<?> collection) {
                captureSuccessfulPush(providerBlockEntity, collection, pattern, inputHolder, descriptions);
            }
        } catch (ReflectiveOperationException ignored) {
            // Advanced AEは任意依存。Provider実装が変わった場合は推測せずIntent取得だけを無効化する。
        }
    }

    private static void captureSuccessfulPush(
            BlockEntity provider,
            Collection<?> rawTargets,
            IPatternDetails pattern,
            KeyCounter[] inputHolder,
            PatternIntentExtractor descriptions) {
        if (provider == null || pattern == null || rawTargets == null || rawTargets.isEmpty()) {
            return;
        }
        if (!(provider.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }

        Direction forcedProviderSide = PatternPushContext.providerSide();
        int targets = 0;
        for (Object rawTarget : rawTargets) {
            if (rawTarget instanceof Direction direction
                    && (forcedProviderSide == null || forcedProviderSide == direction)) {
                targets |= 1 << direction.ordinal();
            }
        }
        if (targets == 0) {
            return;
        }

        ResourceLocation dimension = serverLevel.dimension().location();
        BlockPos providerPos = provider.getBlockPos();
        long now = serverLevel.getGameTime();
        long expires = now + ACOConfig.getRecipeIntentTtlTicks();
        var description = descriptions == null ? PatternIntentExtractor.describeUncached(pattern)
                : descriptions.describe(pattern);
        List<StackIntent> concreteInputs = descriptions == null
                ? PatternIntentExtractor.concreteInputs(inputHolder) : descriptions.describeConcreteInputs(inputHolder);
        long patternExecutions = PatternPushContext.patternExecutions();
        var routes = descriptions == null ? null : descriptions.routes(dimension, providerPos);

        // Match EnumSet's declaration order even if callbacks supply unordered or duplicate targets.
        while (targets != 0) {
            Direction providerSide = DIRECTIONS[Integer.numberOfTrailingZeros(targets)];
            targets &= targets - 1;
            var binding = routes == null ? null : routes.face(providerSide);
            var location = binding != null ? binding.location
                    : new IntentLocation(dimension, providerPos.relative(providerSide), providerSide.getOpposite());
            RecipeIntentRegistry.recordCaptured(
                    binding, location,
                    providerPos,
                    providerSide,
                    description.definitionId(),
                    description.inputs(),
                    concreteInputs,
                    description.outputs(),
                    patternExecutions,
                    now,
                    expires);
        }
    }

    private static Field findField(Class<?> type, String name) throws NoSuchFieldException {
        Class<?> current = type;
        while (current != null) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchFieldException(type.getName() + "." + name);
    }

    private record HostAccessor(Method getBlockEntity, Method getTargets) {
        private static final HostAccessor UNSUPPORTED = new HostAccessor(null, null);
    }
}
