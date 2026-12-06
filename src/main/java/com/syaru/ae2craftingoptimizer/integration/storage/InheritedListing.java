package com.syaru.ae2craftingoptimizer.integration.storage;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;

public final class InheritedListing {
    private InheritedListing() {}
    public static boolean usesExactDefault(Class<?> instanceType, Class<?> api, String name, Class<?> argument) {
        return usesExactDefaultMethod(instanceType, api, name, void.class, argument);
    }

    static boolean usesExactDefaultResult(Class<?> instanceType, Class<?> api, String name, Class<?> result) {
        return usesExactDefaultMethod(instanceType, api, name, result);
    }

    private static boolean usesExactDefaultMethod(Class<?> instanceType, Class<?> api, String name,
            Class<?> result, Class<?>... arguments) {
        try {
            if (instanceType.isInterface() || instanceType.isArray() || instanceType.isPrimitive()
                    || Modifier.isAbstract(instanceType.getModifiers()) || !api.isInterface() || !api.isAssignableFrom(instanceType)
                    || instanceType.getClassLoader() != api.getClassLoader()) return false;
            for (var argument : arguments) if (argument.getClassLoader() != api.getClassLoader()) return false;
            Method expected = api.getDeclaredMethod(name, arguments);
            Method actual = instanceType.getMethod(name, arguments);
            int flags = expected.getModifiers();
            if (!expected.isDefault() || !Modifier.isPublic(flags) || Modifier.isStatic(flags) || Modifier.isAbstract(flags)
                    || Modifier.isNative(flags) || expected.isBridge() || expected.isSynthetic() || expected.isVarArgs()
                    || expected.getReturnType() != result || actual.getDeclaringClass() != api || !actual.equals(expected)) return false;
            for (Method m : api.getDeclaredMethods())
                if (matches(m, name, arguments) && !m.equals(expected)) return false;
            Deque<Class<?>> pending = new ArrayDeque<>();
            for (Class<?> type = instanceType; type != null; type = type.getSuperclass()) {
                for (Method m : type.getDeclaredMethods()) if (matches(m, name, arguments)) return false;
                Collections.addAll(pending, type.getInterfaces());
            }
            Set<Class<?>> seen = new HashSet<>();
            while (!pending.isEmpty()) {
                Class<?> type = pending.remove();
                if (!seen.add(type)) continue;
                Collections.addAll(pending, type.getInterfaces());
                if (type.isAssignableFrom(api)) continue; // api itself, or a supertype that api overrides
                for (Method m : type.getDeclaredMethods())
                    if (matches(m, name, arguments) && (m.getModifiers() & (Modifier.PRIVATE | Modifier.STATIC)) == 0) return false;
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { return false; }
    }
    private static boolean matches(Method m, String name, Class<?>[] arguments) {
        return m.getName().equals(name) && Arrays.equals(m.getParameterTypes(), arguments);
    }
}
