package com.syaru.aco.launcher;

import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.ProtectionDomain;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Read-only verifier for a locally audited deployment. This agent never transforms bytes. */
public final class IngressAgent implements ClassFileTransformer {
    private static volatile IngressAgent active;

    private final Map<String, String> expected;
    private final Set<String> options;
    private final boolean capture;
    private final Map<String, ClassLoader> matched = new ConcurrentHashMap<>();
    private volatile boolean revoked;

    private IngressAgent(Map<String, String> expected, Set<String> options, boolean capture) {
        this.expected = Map.copyOf(expected);
        this.options = options;
        this.capture = capture;
    }

    public static void premain(String profile, Instrumentation instrumentation) {
        var arguments = ManagementFactory.getRuntimeMXBean().getInputArguments();
        if (profile == null || profile.isBlank() || !instrumentation.isRetransformClassesSupported()
                || !arguments.contains("-XX:-EnableDynamicAgentLoading")
                || arguments.contains("-XX:+EnableDynamicAgentLoading")
                || arguments.stream().filter(arg -> arg.startsWith("-javaagent:")).count() != 1
                || arguments.stream().anyMatch(arg -> arg.startsWith("-agentlib:") || arg.startsWith("-agentpath:")
                        || arg.startsWith("-Xrun"))) {
            return;
        }

        var config = new Properties();
        try (var input = Files.newInputStream(Path.of(profile))) {
            config.load(input);
        } catch (IOException | RuntimeException unavailable) {
            return;
        }
        boolean capture = "true".equals(config.getProperty("capture"));
        if (!"1".equals(config.getProperty("aco.ingress.profile"))
                || !capture && !"true".equals(config.getProperty("audited.single"))
                        && !"true".equals(config.getProperty("audited.providerIndex"))
                        && !"true".equals(config.getProperty("audited.infinity"))) return;
        var expected = new HashMap<String, String>();
        for (String name : config.stringPropertyNames()) {
            if (!name.startsWith("class.")) continue;
            String hash = config.getProperty(name);
            if (!(capture && hash.equals("observe")) && !hash.matches("[0-9a-f]{64}")) return;
            expected.put(name.substring("class.".length()), hash);
        }
        var options = config.stringPropertyNames().stream()
                .filter(name -> name.startsWith("audited.") && "true".equals(config.getProperty(name)))
                .map(name -> name.substring("audited.".length()))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        var verifier = new IngressAgent(expected, options, capture);
        instrumentation.addTransformer(verifier, true);
        if (!capture) active = verifier;
    }

    public static boolean active() {
        var verifier = active;
        return verifier != null && !verifier.revoked;
    }

    public static boolean verified(String name) {
        var verifier = active;
        return verifier != null && !verifier.revoked && verifier.matched.containsKey(name);
    }

    public static boolean verified(Class<?> type) {
        var verifier = active;
        return verifier != null && !verifier.revoked && type.getClassLoader() != null
                && verifier.matched.get(type.getName()) == type.getClassLoader();
    }

    public static boolean enabled(String option) {
        var verifier = active;
        return verifier != null && !verifier.revoked && verifier.options.contains(option);
    }

    @Override
    public byte[] transform(ClassLoader loader, String name, Class<?> redefinition,
            ProtectionDomain domain, byte[] bytes) {
        if (revoked || name == null) return null;
        String className = name.replace('/', '.');
        String hash = expected.get(className);
        if (hash == null) return null;
        String observed = digest(bytes);
        if (capture) {
            System.err.println("[ACO ingress] class." + className + "=" + observed);
        } else if (redefinition != null || loader == null || !hash.equals(observed)) {
            revoked = true;
        } else {
            var previous = matched.putIfAbsent(className, loader);
            if (previous != null && previous != loader) revoked = true;
        }
        return null;
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
