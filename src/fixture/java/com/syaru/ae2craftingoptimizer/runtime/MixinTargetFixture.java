package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

/**
 * Every mixin of the config is checked against the target classes on the fixture classpath (the
 * same AE2, Advanced AE, GTCEu, Mekanism and Minecraft builds the mod is compiled against): injector
 * method selectors and {@code require} counts, injection points (HEAD, RETURN, TAIL, INVOKE and FIELD target,
 * opcode and ordinal), handler signatures, {@code @Shadow}, {@code @Accessor} and {@code @Invoker} members, and SRG
 * aliases against the official names through the Forge SRG map. A {@code @Pseudo} target that is not on
 * the classpath cannot be checked here and is reported with the members it relies on.
 *
 * <p>No mixin of the mod may use {@code @Redirect}: Mixin applies only one redirect per call, so a
 * second mod redirecting the same call (AE2 Machines on Advanced AE's {@code pushPattern}) fails its
 * required injection and the game does not start. Arguments are changed with {@code @ModifyVariable}
 * (argsOnly, HEAD), which leaves every call of the target method as compiled.</p>
 */
public final class MixinTargetFixture {
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String PSEUDO = "Lorg/spongepowered/asm/mixin/Pseudo;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String MODIFY_VARIABLE = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";
    private static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";
    private static final String INVOKER = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String RETURNABLE = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final Pattern SRG = Pattern.compile("[mf]_\\d+_");

    private final Map<String, Map<String, String>> srgToOfficial = new HashMap<>();
    private final List<String> unverified = new ArrayList<>();
    private int injectors;
    private int members;
    private int srgAliases;

    private MixinTargetFixture() {
    }

    public static void main(String[] args) throws IOException {
        MixinTargetFixture fixture = new MixinTargetFixture();
        fixture.loadSrg(Path.of(System.getProperty("aco.srgMap")));
        Path config = Path.of(System.getProperty("aco.mixinConfig"));
        Path classes = Path.of(System.getProperty("aco.mixinClasses"));
        int count = fixture.checkConfig(config, classes);
        System.out.println("  " + count + " mixins, " + fixture.injectors + " injectors, " + fixture.members
                + " shadow/accessor/invoker members, " + fixture.srgAliases + " SRG aliases verified");
        for (String line : fixture.unverified) {
            System.out.println("  UNVERIFIED (target not on the classpath): " + line);
        }
        System.out.println("Mixin target fixture passed");
    }

    private int checkConfig(Path config, Path classes) throws IOException {
        JsonObject json = JsonParser.parseString(Files.readString(config, StandardCharsets.UTF_8)).getAsJsonObject();
        Path optional = config.resolveSibling("ae2_crafting_optimizer.compat.mixins.json");
        JsonObject compat = JsonParser.parseString(Files.readString(optional, StandardCharsets.UTF_8)).getAsJsonObject();
        check(!compat.get("required").getAsBoolean() && compat.get("injectors").getAsJsonObject()
                .get("defaultRequire").getAsInt() == 0, "optional targets must not be required");
        check(json.get("package").equals(compat.get("package")), "shared mixin root");
        Path pkg = classes.resolve(json.get("package").getAsString().replace('.', '/'));
        List<String> names = new ArrayList<>();
        List<String> optionalNames = new ArrayList<>();
        for (var file : List.of(json, compat)) {
            for (String section : List.of("mixins", "client")) {
                if (file.has(section)) {
                    for (JsonElement name : file.getAsJsonArray(section)) {
                        names.add(name.getAsString().replace('.', '/'));
                        if (file == compat) {
                            optionalNames.add(name.getAsString());
                        }
                    }
                }
            }
        }
        try (var listed = Files.walk(pkg)) {
            List<String> compiled = listed.map(p -> pkg.relativize(p).toString().replace('\\', '/'))
                    .filter(n -> n.endsWith(".class") && !n.contains("$")).map(n -> n.substring(0, n.length() - 6))
                    .sorted().toList();
            check(compiled.equals(names.stream().sorted().toList()),
                    "every compiled mixin is listed in the config and nothing else: " + compiled + " vs " + names);
        }
        for (String name : names) {
            if (optionalNames.contains(name.replace('/', '.')) && !shapeOn(name)) {
                unverified.add(simple(name) + ": off by its structural check on this classpath, as the plugin leaves it");
                continue;
            }
            checkMixin(read(Files.readAllBytes(pkg.resolve(name + ".class"))));
        }
        return names.size();
    }

    /**
     * Whether the compat plugin would apply {@code name} to the classes on this classpath. An ExtendedAE Plus jar in
     * {@code libs/} is one build: the other build's pair (1.5.5 or 1.6.4) is never applied to it, so its targets are
     * not checked against it.
     */
    private static boolean shapeOn(String name) {
        return com.syaru.ae2craftingoptimizer.compat.AcoCompatMixinPlugin.compatible(simple(name),
                ClassLoader::getSystemResourceAsStream);
    }

    private void loadSrg(Path path) throws IOException {
        check(Files.isRegularFile(path), "SRG map present: " + path);
        Map<String, String> current = null;
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            if (line.startsWith("tsrg2")) {
                continue;
            }
            if (!line.startsWith("\t")) {
                current = new HashMap<>();
                srgToOfficial.put(line.split(" ")[0], current);
            } else if (!line.startsWith("\t\t") && current != null) {
                String[] parts = line.trim().split(" ");
                if (parts.length == 3) {
                    current.put(parts[0] + parts[1], parts[2] + parts[1]);
                } else if (parts.length == 2) {
                    current.put(parts[0], parts[1]);
                }
            }
        }
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static ClassNode target(String internalName) throws IOException {
        try (InputStream in = ClassLoader.getSystemResourceAsStream(internalName + ".class")) {
            return in == null ? null : read(in.readAllBytes());
        }
    }

    private void checkMixin(ClassNode mixin) throws IOException {
        AnnotationNode annotation = find(mixin.invisibleAnnotations, mixin.visibleAnnotations, MIXIN);
        check(annotation != null, mixin.name + " has @Mixin");
        check(Boolean.FALSE.equals(value(annotation, "remap")), mixin.name + " uses remap = false (no refmap)");
        boolean pseudo = find(mixin.invisibleAnnotations, mixin.visibleAnnotations, PSEUDO) != null;
        List<String> targets = new ArrayList<>();
        for (Object type : list(value(annotation, "value"))) {
            targets.add(((Type) type).getInternalName());
        }
        for (Object name : list(value(annotation, "targets"))) {
            targets.add(((String) name).replace('.', '/'));
        }
        check(!targets.isEmpty(), mixin.name + " names a target");
        for (String targetName : targets) {
            ClassNode target = target(targetName);
            if (target == null) {
                check(pseudo, mixin.name + ": a non-@Pseudo target must be on the classpath: " + targetName);
                unverified.add(simple(mixin.name) + " -> " + targetName + " " + relied(mixin));
                continue;
            }
            if (mixin.name.endsWith("/CutterLookupMixin") && !mergeOverclockLookups(target)) {
                unverified.add("CutterLookupMixin: AE2 Overclocked absent");
                continue;
            }
            checkMembers(mixin, target);
        }
    }

    /** Check the actual declarations injected into the slicer by AE2 Overclocked before injection. */
    private static boolean mergeOverclockLookups(ClassNode target) throws IOException {
        ClassNode provider = target("moakiee/mixin/MixinCircuitCutterOverclock");
        if (provider == null) {
            return false;
        }
        var mixin = find(provider.invisibleAnnotations, provider.visibleAnnotations, MIXIN);
        check(list(value(mixin, "targets")).contains(target.name.replace('/', '.')), "both mixins target the slicer");
        for (String name : List.of("ae2oc_getField", "ae2oc_getMethod")) {
            List<MethodNode> methods = provider.methods.stream().filter(m -> m.name.equals(name)).toList();
            check(methods.size() == 1, "single declaration " + name);
            MethodNode declared = methods.get(0);
            check(method(target, name, declared.desc) == null, "no conflicting helper " + name);
            target.methods.add(declared);
        }
        return true;
    }

    /** The target members a mixin relies on, for the report of an unverifiable target. */
    private static List<String> relied(ClassNode mixin) {
        List<String> names = new ArrayList<>();
        for (FieldNode field : mixin.fields) {
            if (find(field.invisibleAnnotations, field.visibleAnnotations, SHADOW) != null) {
                names.add("field " + field.name + " " + field.desc);
            }
        }
        for (MethodNode method : mixin.methods) {
            if (find(method.invisibleAnnotations, method.visibleAnnotations, SHADOW) != null) {
                names.add("method " + method.name + method.desc);
            }
            AnnotationNode inject = find(method.invisibleAnnotations, method.visibleAnnotations, INJECT);
            if (inject != null) {
                names.add("inject " + list(value(inject, "method")));
            }
        }
        return names;
    }

    private void checkMembers(ClassNode mixin, ClassNode target) {
        for (FieldNode field : mixin.fields) {
            if (find(field.invisibleAnnotations, field.visibleAnnotations, SHADOW) != null) {
                members++;
                check(field(target, field.name, field.desc) != null,
                        simple(mixin.name) + ": @Shadow field " + field.name + " " + field.desc + " in " + target.name);
            }
        }
        for (MethodNode method : mixin.methods) {
            checkMethod(mixin, target, method);
        }
    }

    private void checkMethod(ClassNode mixin, ClassNode target, MethodNode method) {
        String where = simple(mixin.name) + "." + method.name;
        if (find(method.invisibleAnnotations, method.visibleAnnotations, SHADOW) != null) {
            members++;
            check(method(target, method.name, method.desc) != null,
                    where + ": @Shadow method " + method.name + method.desc + " in " + target.name);
        }
        AnnotationNode accessor = find(method.invisibleAnnotations, method.visibleAnnotations, ACCESSOR);
        if (accessor != null) {
            members++;
            checkAccessor(target, method, accessor, where);
        }
        AnnotationNode invoker = find(method.invisibleAnnotations, method.visibleAnnotations, INVOKER);
        if (invoker != null) {
            members++;
            String name = value(invoker, "value") instanceof String explicit ? explicit
                    : uncapitalize(method.name.replaceFirst("^(call|invoke)", ""));
            check(method(target, name, method.desc) != null, where + ": @Invoker target " + name + method.desc);
        }
        AnnotationNode inject = find(method.invisibleAnnotations, method.visibleAnnotations, INJECT);
        if (inject != null) {
            injectors++;
            checkInject(target, method, inject, where);
        }
        checkInjectorKinds(method, where);
        check(find(method.invisibleAnnotations, method.visibleAnnotations, REDIRECT) == null,
                where + ": no @Redirect (another mod's redirect of the same call would fail to apply)");
        AnnotationNode modify = find(method.invisibleAnnotations, method.visibleAnnotations, MODIFY_VARIABLE);
        if (modify != null) {
            injectors++;
            checkModifyArgument(target, method, modify, where);
        }
    }

    private static void checkAccessor(ClassNode target, MethodNode method, AnnotationNode accessor, String where) {
        Type[] args = Type.getArgumentTypes(method.desc);
        String desc = args.length == 0 ? Type.getReturnType(method.desc).getDescriptor() : args[0].getDescriptor();
        String name = value(accessor, "value") instanceof String explicit ? explicit
                : uncapitalize(method.name.replaceFirst("^(get|is|set)", ""));
        check(field(target, name, desc) != null, where + ": @Accessor field " + name + " " + desc);
    }

    /** The target methods named by an injector's selectors; SRG aliases must map to a listed official name. */
    private List<MethodNode> selected(ClassNode target, List<?> selectors, String where) {
        List<MethodNode> matched = new ArrayList<>();
        List<String> official = new ArrayList<>();
        for (Object selector : selectors) {
            String spec = (String) selector;
            int paren = spec.indexOf('(');
            String name = paren < 0 ? spec : spec.substring(0, paren);
            String desc = paren < 0 ? null : spec.substring(paren);
            if (SRG.matcher(name).matches()) {
                continue;
            }
            official.add(name);
            int before = matched.size();
            for (MethodNode method : target.methods) {
                if (method.name.equals(name) && (desc == null || desc.equals(method.desc))) {
                    matched.add(method);
                }
            }
            check(matched.size() > before, where + ": selector " + spec + " matches a method of " + target.name);
        }
        for (Object selector : selectors) {
            String name = (String) selector;
            if (SRG.matcher(name).matches()) {
                srgAliases++;
                checkSrgAlias(target, name, official, where);
            }
        }
        return matched;
    }

    /**
     * An SRG alias names a vanilla method: declared by the target when it is a Minecraft class, else by the
     * nearest Minecraft superclass whose method the target (a mod class) overrides under its official name.
     */
    private void checkSrgAlias(ClassNode target, String srg, List<String> official, String where) {
        boolean found = false;
        boolean mapped = false;
        for (ClassNode owner = target; owner != null && !found; owner = superclass(owner)) {
            Map<String, String> names = srgToOfficial.get(owner.name);
            mapped |= names != null;
            for (Map.Entry<String, String> row : names == null ? Map.<String, String>of().entrySet() : names.entrySet()) {
                if (row.getKey().startsWith(srg + "(")) {
                    String mappedName = row.getValue();
                    String name = mappedName.substring(0, mappedName.indexOf('('));
                    found |= official.contains(name)
                            && method(target, name, mappedName.substring(mappedName.indexOf('('))) != null;
                }
            }
        }
        check(mapped, where + ": " + target.name + " or a superclass is in the SRG map");
        check(found, where + ": SRG alias " + srg + " of " + target.name + " is one of " + official);
    }

    private static ClassNode superclass(ClassNode node) {
        try {
            return node.superName == null ? null : target(node.superName);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private void checkInject(ClassNode target, MethodNode handler, AnnotationNode inject, String where) {
        List<MethodNode> matched = selected(target, list(value(inject, "method")), where);
        Object require = value(inject, "require");
        check(require == null || matched.size() >= (Integer) require,
                where + ": require " + require + " but " + matched.size() + " methods");
        for (Object at : list(value(inject, "at"))) {
            for (MethodNode method : matched) {
                checkPoint(method, (AnnotationNode) at, where);
                checkCallback(target, method, handler, where);
            }
        }
    }

    private static void checkCallback(ClassNode target, MethodNode method, MethodNode handler, String where) {
        Type[] targetArgs = Type.getArgumentTypes(method.desc);
        Type[] handlerArgs = Type.getArgumentTypes(handler.desc);
        boolean returns = Type.getReturnType(method.desc) != Type.VOID_TYPE;
        String callback = returns ? RETURNABLE : CALLBACK;
        check(Type.getReturnType(handler.desc) == Type.VOID_TYPE, where + ": an @Inject handler returns void");
        check(isStatic(method) == isStatic(handler), where + ": static matches " + target.name + "." + method.name);
        check(!isStatic(handler) || (handler.access & Opcodes.ACC_PRIVATE) != 0,
                where + ": Mixin requires a private static handler");
        boolean bare = handlerArgs.length == 1 && handlerArgs[0].getInternalName().equals(callback);
        boolean full = handlerArgs.length > targetArgs.length
                && Arrays.equals(Arrays.copyOf(handlerArgs, targetArgs.length), targetArgs)
                && handlerArgs[targetArgs.length].getInternalName().equals(callback);
        check(bare || full, where + ": handler " + handler.desc + " fits " + method.name + method.desc);
    }

    private static void checkPoint(MethodNode method, AnnotationNode at, String where) {
        String kind = (String) value(at, "value");
        switch (kind) {
            case "HEAD" -> check(method.instructions.size() > 0, where + ": HEAD of a method with code");
            case "RETURN", "TAIL" -> check(returns(method) > 0, where + ": " + kind + " of " + method.name);
            case "INVOKE" -> {
                String targetDesc = (String) value(at, "target");
                Integer ordinal = (Integer) value(at, "ordinal");
                check(invocations(method, targetDesc).size() > (ordinal == null ? 0 : ordinal),
                        where + ": " + targetDesc + " ordinal " + ordinal + " in " + method.name);
            }
            case "FIELD" -> {
                String field = (String) value(at, "target");
                Integer ordinal = (Integer) value(at, "ordinal");
                check(fieldAccesses(method, field, (Integer) value(at, "opcode")) > (ordinal == null ? 0 : ordinal),
                        where + ": " + field + " ordinal " + ordinal + " in " + method.name);
            }
            case "NEW" -> {
                String type = (String) value(at, "target");
                Integer ordinal = (Integer) value(at, "ordinal");
                check(allocations(method, type) > (ordinal == null ? 0 : ordinal),
                        where + ": NEW " + type + " ordinal " + ordinal + " in " + method.name);
            }
            default -> check(false, where + ": unexpected injection point " + kind);
        }
    }

    /** Only @Inject and @ModifyVariable change target code; nothing overwrites or replaces a call or constant. */
    private static void checkInjectorKinds(MethodNode method, String where) {
        for (List<AnnotationNode> nodes : Arrays.asList(method.invisibleAnnotations, method.visibleAnnotations)) {
            for (AnnotationNode node : nodes == null ? List.<AnnotationNode>of() : nodes) {
                boolean injector = node.desc.startsWith("Lorg/spongepowered/asm/mixin/injection/")
                        || node.desc.equals("Lorg/spongepowered/asm/mixin/Overwrite;");
                check(!injector || node.desc.equals(INJECT) || node.desc.equals(MODIFY_VARIABLE),
                        where + ": non-destructive injectors only, found " + node.desc);
            }
        }
    }

    /**
     * An argument change: argsOnly at HEAD, the handler takes and returns the argument's type, and the
     * target method has an argument of that type at the given ordinal.
     */
    private void checkModifyArgument(ClassNode target, MethodNode handler, AnnotationNode modify, String where) {
        List<MethodNode> matched = selected(target, list(value(modify, "method")), where);
        Object require = value(modify, "require");
        check(require == null || matched.size() >= (Integer) require, where + ": require " + require);
        check(Boolean.TRUE.equals(value(modify, "argsOnly")), where + ": @ModifyVariable is argsOnly");
        AnnotationNode at = (AnnotationNode) value(modify, "at");
        check("HEAD".equals(value(at, "value")), where + ": @ModifyVariable at HEAD");
        Type[] handlerArgs = Type.getArgumentTypes(handler.desc);
        check(handlerArgs.length >= 1 && handlerArgs[0].equals(Type.getReturnType(handler.desc)),
                where + ": handler " + handler.desc + " returns the modified argument type");
        int ordinal = value(modify, "ordinal") instanceof Integer explicit ? explicit : 0;
        for (MethodNode method : matched) {
            boolean captures = method.name.equals("ae2oc_getField") || method.name.equals("ae2oc_getMethod");
            Type[] captured = Arrays.copyOfRange(handlerArgs, 1, handlerArgs.length);
            check(captures ? Arrays.equals(captured, Type.getArgumentTypes(method.desc)) : captured.length == 0,
                    where + ": handler must capture exactly the declared helper arguments");
            check(isStatic(method) == isStatic(handler), where + ": static matches " + method.name);
            int seen = 0;
            for (Type arg : Type.getArgumentTypes(method.desc)) {
                seen += arg.equals(handlerArgs[0]) ? 1 : 0;
            }
            check(seen > ordinal, where + ": " + method.name + method.desc + " has argument " + handlerArgs[0]
                    + " #" + ordinal);
        }
    }

    /** How many {@code NEW type} instructions {@code method} holds. */
    private static int allocations(MethodNode method, String type) {
        int count = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof TypeInsnNode alloc && alloc.getOpcode() == Opcodes.NEW && alloc.desc.equals(type)) {
                count++;
            }
        }
        return count;
    }

    /** The accesses of {@code fieldDesc} ({@code Lowner;name:desc}) in the method, by {@code opcode} if given. */
    private static int fieldAccesses(MethodNode method, String fieldDesc, Integer opcode) {
        String owner = fieldDesc.substring(1, fieldDesc.indexOf(';'));
        String rest = fieldDesc.substring(fieldDesc.indexOf(';') + 1);
        String name = rest.substring(0, rest.indexOf(':'));
        String desc = rest.substring(rest.indexOf(':') + 1);
        int count = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode access && access.owner.equals(owner) && access.name.equals(name)
                    && access.desc.equals(desc) && (opcode == null || access.getOpcode() == opcode)) {
                count++;
            }
        }
        return count;
    }

    private static List<MethodInsnNode> invocations(MethodNode method, String targetDesc) {
        String owner = targetDesc.substring(1, targetDesc.indexOf(';'));
        String rest = targetDesc.substring(targetDesc.indexOf(';') + 1);
        String name = rest.substring(0, rest.indexOf('('));
        String desc = rest.substring(rest.indexOf('('));
        List<MethodInsnNode> calls = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && call.desc.equals(desc)) {
                calls.add(call);
            }
        }
        return calls;
    }

    private static int returns(MethodNode method) {
        int count = 0;
        for (AbstractInsnNode insn : method.instructions) {
            int op = insn.getOpcode();
            if (op >= Opcodes.IRETURN && op <= Opcodes.RETURN) {
                count++;
            }
        }
        return count;
    }

    private static boolean isStatic(MethodNode method) {
        return (method.access & Opcodes.ACC_STATIC) != 0;
    }

    private static FieldNode field(ClassNode target, String name, String desc) {
        return target.fields.stream().filter(f -> f.name.equals(name) && f.desc.equals(desc)).findFirst().orElse(null);
    }

    private static MethodNode method(ClassNode target, String name, String desc) {
        return target.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst()
                .orElse(null);
    }

    private static AnnotationNode find(List<AnnotationNode> invisible, List<AnnotationNode> visible, String desc) {
        for (List<AnnotationNode> nodes : Arrays.asList(invisible, visible)) {
            if (nodes != null) {
                for (AnnotationNode node : nodes) {
                    if (node.desc.equals(desc)) {
                        return node;
                    }
                }
            }
        }
        return null;
    }

    private static Object value(AnnotationNode node, String key) {
        if (node.values != null) {
            for (int i = 0; i < node.values.size(); i += 2) {
                if (node.values.get(i).equals(key)) {
                    return node.values.get(i + 1);
                }
            }
        }
        return null;
    }

    private static List<?> list(Object value) {
        return value == null ? List.of() : value instanceof List<?> values ? values : List.of(value);
    }

    private static String uncapitalize(String name) {
        return name.isEmpty() ? name : Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    private static String simple(String internalName) {
        return internalName.substring(internalName.lastIndexOf('/') + 1);
    }
}
