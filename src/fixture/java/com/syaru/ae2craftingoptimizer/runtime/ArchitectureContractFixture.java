package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The borders between ACO's packages, read from the sources of the mod ({@code aco.sources}), so that a change that
 * crosses one fails the build:
 * <ol>
 *   <li>no two packages depend on each other, directly or through others;</li>
 *   <li>the public API ({@code v3.api.v5}) names no other package of the mod, but for {@code AcoUnifiedApi}, whose
 *       signatures have always held {@code v3.plan.UnifiedPlan} (add-ons are compiled against them);</li>
 *   <li>the planner ({@code big}) names {@code api} and the public API only;</li>
 *   <li>only mixins name mixins;</li>
 *   <li>nothing makes one of AE2's own crafting calculations; the one class that extends it only carries a plan and
 *       refuses to run;</li>
 *   <li>the classes others look up by name are where they look.</li>
 * </ol>
 * A reference is a class of the mod named in code, imported or in full; comments and strings are not read. Each rule is
 * then shown to find a class that breaks it.
 */
public final class ArchitectureContractFixture {
    private static final String ROOT = "com.syaru.ae2craftingoptimizer";
    private static final String API = "v3.api.v5";
    private static final Pattern REFERENCE = Pattern.compile(Pattern.quote(ROOT) + "((?:\\.[a-z][a-z0-9_]*)*)\\.([A-Z]\\w*|\\*)");
    private static final Pattern SKIPPED = Pattern.compile(
            "\"\"\".*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])+'|//[^\\n]*|/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern MAKES = Pattern.compile("\\bnew\\s+(?:appeng\\.crafting\\.)?CraftingCalculation\\b");
    private static final Pattern EXTENDS = Pattern.compile("\\bextends\\s+(?:appeng\\.crafting\\.)?CraftingCalculation\\b");
    /** The one calculation that is AE2's by type: it carries a finished plan of ACO's planner. */
    private static final String CARRIER = "unified.plan.VmPlans";
    /** Looked up by name: by add-ons, and by the compat mixin config. */
    private static final Set<String> NAMED = Set.of("unified.AcoV5", "compat.AcoCompatMixinPlugin");
    /** {@code class > class}: the references the public API may keep. */
    private static final Set<String> KEPT = Set.of(API + ".AcoUnifiedApi > v3.plan.UnifiedPlan");

    private ArchitectureContractFixture() {
    }

    /** The mod's classes by their names below {@link #ROOT}, each with its code. */
    private record Sources(Map<String, String> code) {
        static Sources read(Path root) throws IOException {
            Map<String, String> code = new TreeMap<>();
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file : (Iterable<Path>) files.filter(path -> path.toString().endsWith(".java"))::iterator) {
                    String name = root.relativize(file).toString().replace('\\', '/').replace('/', '.');
                    code.put(name.substring(0, name.length() - ".java".length()), code(Files.readString(file)));
                }
            }
            code.remove("package-info");
            return new Sources(code);
        }

        /** These sources and class {@code name} of {@code text}. */
        Sources with(String name, String text) {
            Map<String, String> more = new TreeMap<>(code);
            more.put(name, code(text));
            return new Sources(more);
        }

        Sources without(String name) {
            Map<String, String> less = new TreeMap<>(code);
            less.remove(name);
            return new Sources(less);
        }

        private static String code(String text) {
            return SKIPPED.matcher(text).replaceAll(" ");
        }

        /** The classes of the mod's other packages that {@code name} names. */
        Set<String> references(String name) {
            Set<String> found = new TreeSet<>();
            Matcher matcher = REFERENCE.matcher(code.get(name));
            while (matcher.find()) {
                String other = matcher.group(1).isEmpty() ? "" : matcher.group(1).substring(1);
                if (!other.equals(packageOf(name))) {
                    found.add(other.isEmpty() ? matcher.group(2) : other + "." + matcher.group(2));
                }
            }
            return found;
        }
    }

    private static String packageOf(String name) {
        return name.substring(0, Math.max(0, name.lastIndexOf('.')));
    }

    private static boolean mixin(String name) {
        return packageOf(name).equals("mixin") || packageOf(name).startsWith("mixin.");
    }

    public static void main(String[] args) throws IOException {
        Sources sources = Sources.read(Path.of(System.getProperty("aco.sources")));
        check(sources.code().size() > 300, "the mod's sources: " + sources.code().size() + " classes");
        List<String> broken = violations(sources);
        check(broken.isEmpty(), broken.size() + " references cross a border of the architecture:\n  "
                + String.join("\n  ", broken));
        finds(sources);
        System.out.println("Architecture contract fixture passed (" + sources.code().size() + " classes in "
                + graph(sources).size() + " packages, no cycles)");
    }

    private static List<String> violations(Sources sources) {
        List<String> broken = new ArrayList<>(cycles(graph(sources)));
        for (String name : sources.code().keySet()) {
            for (String other : sources.references(name)) {
                String reference = name + " > " + other;
                String why = refusal(name, other);
                if (why != null && !KEPT.contains(reference)) {
                    broken.add(reference + ": " + why);
                }
            }
            calculations(name, sources.code().get(name), broken);
        }
        for (String name : NAMED) {
            if (!sources.code().containsKey(name)) {
                broken.add(name + ": looked up by this name, and not there");
            }
        }
        return broken;
    }

    /** Why {@code name} may not name {@code other}, a class of another package, or null. */
    private static String refusal(String name, String other) {
        String from = packageOf(name);
        String to = packageOf(other);
        if (from.equals(API)) {
            return "the public API names nothing else of the mod";
        }
        if (from.equals("big") && !to.equals("api") && !to.equals(API)) {
            return "the planner names api and " + API + " only";
        }
        return mixin(other) && !mixin(name) ? "only mixins name mixins" : null;
    }

    private static void calculations(String name, String code, List<String> broken) {
        if (MAKES.matcher(code).find()) {
            broken.add(name + ": makes one of AE2's own crafting calculations");
        }
        if (EXTENDS.matcher(code).find() && !name.equals(CARRIER)) {
            broken.add(name + ": extends AE2's own crafting calculation");
        }
    }

    /** Each package with the packages its classes name. */
    private static Map<String, Set<String>> graph(Sources sources) {
        Map<String, Set<String>> graph = new TreeMap<>();
        for (String name : sources.code().keySet()) {
            Set<String> to = graph.computeIfAbsent(packageOf(name), key -> new TreeSet<>());
            for (String other : sources.references(name)) {
                to.add(packageOf(other));
            }
        }
        return graph;
    }

    /** The groups of packages that depend on each other. */
    private static List<String> cycles(Map<String, Set<String>> graph) {
        Map<String, Set<String>> reached = new TreeMap<>();
        for (String from : graph.keySet()) {
            reached.put(from, reachable(graph, from));
        }
        Set<String> groups = new TreeSet<>();
        for (String from : graph.keySet()) {
            Set<String> group = new TreeSet<>();
            for (String to : reached.get(from)) {
                if (!to.equals(from) && reached.getOrDefault(to, Set.of()).contains(from)) {
                    group.add(to.isEmpty() ? "(root)" : to);
                }
            }
            if (!group.isEmpty()) {
                group.add(from.isEmpty() ? "(root)" : from);
                groups.add("packages depend on each other: " + group);
            }
        }
        return List.copyOf(groups);
    }

    private static Set<String> reachable(Map<String, Set<String>> graph, String from) {
        Set<String> seen = new TreeSet<>();
        List<String> open = new ArrayList<>(graph.get(from));
        while (!open.isEmpty()) {
            String next = open.remove(open.size() - 1);
            if (seen.add(next)) {
                open.addAll(graph.getOrDefault(next, Set.of()));
            }
        }
        return seen;
    }

    /** Every rule finds a class that breaks it, and none is misled by a comment, a string or a wildcard. */
    private static void finds(Sources sources) {
        finds(sources.with("api.Probe", uses("unified.front.Fronts")), "packages depend on each other: [api, ");
        finds(sources.with(API + ".Probe", uses("v3.core.KeyIndex")), API + ".Probe > v3.core.KeyIndex");
        finds(sources.with(API + ".Probe", uses("v3.plan.UnifiedPlan")), API + ".Probe > v3.plan.UnifiedPlan");
        finds(sources.with("big.Probe", uses("runtime.bulk.Lanes")), "big.Probe > runtime.bulk.Lanes");
        finds(sources.with("big.Probe", uses("compat.extendedae.TearCards")), "big.Probe > compat.extendedae.TearCards");
        finds(sources.with("big.Probe", uses("v3.core.*")), "big.Probe > v3.core.*");
        finds(sources.with("big.Probe", "class Probe { Object it = " + ROOT + ".order.OrderNetwork.class; }"),
                "big.Probe > order.OrderNetwork");
        finds(sources.with("unified.front.Probe", uses("mixin.KeyCounterAccessor")),
                "unified.front.Probe > mixin.KeyCounterAccessor");
        finds(sources.with("big.Probe", "class Probe { Object it = new CraftingCalculation(null); }"),
                "big.Probe: makes one of AE2's");
        finds(sources.with("unified.plan.Probe", "class Probe extends CraftingCalculation { }"),
                "unified.plan.Probe: extends AE2's");
        finds(sources.without("unified.AcoV5"), "unified.AcoV5: looked up by this name");
        List<String> quiet = violations(sources.with("big.Probe", "/** {@link " + ROOT + ".order.OrderNetwork} */\n"
                + "class Probe { // " + ROOT + ".mixin.X\n String it = \"" + ROOT + ".compat.Y // \\\" new CraftingCalculation(\"; }"));
        check(quiet.isEmpty(), "comments and strings are not references: " + quiet);
    }

    private static String uses(String other) {
        return "import " + ROOT + "." + other + ";\nclass Probe { }";
    }

    private static void finds(Sources sources, String violation) {
        List<String> broken = violations(sources);
        check(broken.stream().anyMatch(found -> found.startsWith(violation)), "found: " + violation + " in " + broken);
    }
}
