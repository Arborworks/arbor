package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Emits docs/api-schema.json: a language-neutral description of the public api module (every public type of
 * {@code dev.danielstephenson.arbor.api}, its methods, which of them are default methods, and the event
 * registrations of {@code Events} with their payload types and whether the event can be cancelled), read by reflection
 * over the compiled classes. Binding generators for other languages start from this file (docs/design/polyglot.md).
 *
 * <pre>
 *   ApiSchemaTool write docs/api-schema.json    regenerate the checked-in copy
 *   ApiSchemaTool check docs/api-schema.json    exit 1 when the checked-in copy is stale
 * </pre>
 * The output is deterministic (sorted, no timestamps). The Gradle task {@code apiSchemaCheck} runs the check
 * as part of {@code check}.
 */
public final class ApiSchemaTool {
    static final String PACKAGE = "dev.danielstephenson.arbor.api";
    static final int SCHEMA_VERSION = 1;

    private ApiSchemaTool() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !(args[0].equals("write") || args[0].equals("check"))) {
            System.err.println("usage: ApiSchemaTool write|check <file>");
            System.exit(2);
        }
        String json = generate();
        Path file = Path.of(args[1]);
        if (args[0].equals("write")) {
            Files.writeString(file, json, StandardCharsets.UTF_8);
            System.out.println("wrote " + file);
            return;
        }
        String have = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
        if (!have.equals(json)) {
            System.err.println(file + " is stale: the api module changed. Run ./gradlew apiSchema and commit the result.");
            System.exit(1);
        }
        System.out.println("api schema up to date: " + file);
    }

    static String generate() throws IOException, URISyntaxException, ClassNotFoundException {
        Map<String, Class<?>> types = new TreeMap<>();
        for (String name : classNames()) {
            Class<?> c = Class.forName(name, false, ApiSchemaTool.class.getClassLoader());
            if (Modifier.isPublic(c.getModifiers()) && !c.isAnonymousClass() && !c.isSynthetic()) {
                types.put(c.getSimpleName(), c);
            }
        }
        StringBuilder out = new StringBuilder();
        out.append("{\n  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n  \"package\": ").append(q(PACKAGE)).append(",\n");
        out.append("  \"events\": [\n");
        List<String> events = new ArrayList<>();
        Class<?> eventsType = types.get("Events");
        if (eventsType != null) {
            for (Method m : sortedMethods(eventsType)) {
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == Consumer.class && m.getName().startsWith("on")) {
                    Type payload = ((ParameterizedType) m.getGenericParameterTypes()[0]).getActualTypeArguments()[0];
                    Class<?> pc = payload instanceof Class<?> k ? k : null;
                    boolean cancellable = pc != null && dev.danielstephenson.arbor.api.Cancellable.class.isAssignableFrom(pc);
                    events.add("    {\"register\": " + q(m.getName()) + ", \"payload\": " + q(typeName(payload))
                            + ", \"cancellable\": " + cancellable + ", \"default\": " + m.isDefault() + "}");
                }
            }
        }
        out.append(String.join(",\n", events)).append("\n  ],\n  \"types\": [\n");
        List<String> typeJson = new ArrayList<>();
        for (Class<?> c : types.values()) {
            typeJson.add(describe(c));
        }
        out.append(String.join(",\n", typeJson)).append("\n  ]\n}\n");
        return out.toString();
    }

    private static List<String> classNames() throws IOException, URISyntaxException {
        var location = dev.danielstephenson.arbor.api.Events.class.getProtectionDomain().getCodeSource().getLocation();
        Path root = Path.of(location.toURI());
        List<String> names = new ArrayList<>();
        if (Files.isDirectory(root)) {
            Path pkg = root.resolve(PACKAGE.replace('.', '/'));
            try (Stream<Path> s = Files.list(pkg)) {
                s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".class"))
                        .forEach(n -> names.add(PACKAGE + "." + n.substring(0, n.length() - 6)));
            }
        } else {
            try (JarFile jar = new JarFile(root.toFile())) {
                jar.stream().map(JarEntry::getName).filter(n -> n.startsWith(PACKAGE.replace('.', '/') + "/") && n.endsWith(".class"))
                        .forEach(n -> names.add(n.substring(0, n.length() - 6).replace('/', '.')));
            }
        }
        names.removeIf(n -> n.contains("$") || n.endsWith("package-info"));
        names.sort(Comparator.naturalOrder());
        return names;
    }

    private static List<Method> sortedMethods(Class<?> c) {
        List<Method> ms = new ArrayList<>();
        for (Method m : c.getDeclaredMethods()) {
            if (Modifier.isPublic(m.getModifiers()) && !m.isSynthetic() && !m.isBridge()) {
                ms.add(m);
            }
        }
        ms.sort(Comparator.comparing(Method::getName).thenComparing(m -> signature(m)));
        return ms;
    }

    private static String signature(Method m) {
        StringBuilder b = new StringBuilder();
        for (Type t : m.getGenericParameterTypes()) {
            b.append(typeName(t)).append(',');
        }
        return b.toString();
    }

    private static String describe(Class<?> c) {
        String kind = c.isAnnotation() ? "annotation" : c.isEnum() ? "enum" : c.isRecord() ? "record" : c.isInterface() ? "interface" : "class";
        StringBuilder b = new StringBuilder("    {\"name\": ").append(q(c.getSimpleName())).append(", \"kind\": ").append(q(kind));
        if (c.isAnnotationPresent(dev.danielstephenson.arbor.api.Experimental.class)) {
            b.append(", \"experimental\": true");
        }
        List<String> supers = new ArrayList<>();
        for (Type t : c.getGenericInterfaces()) {
            supers.add(q(typeName(t)));
        }
        if (!supers.isEmpty()) {
            b.append(", \"extends\": [").append(String.join(", ", supers)).append("]");
        }
        if (c.isEnum()) {
            List<String> consts = new ArrayList<>();
            for (Object k : c.getEnumConstants()) {
                consts.add(q(((Enum<?>) k).name()));
            }
            b.append(", \"constants\": [").append(String.join(", ", consts)).append("]");
        }
        if (c.isRecord()) {
            List<String> comps = new ArrayList<>();
            for (RecordComponent rc : c.getRecordComponents()) {
                comps.add("{\"name\": " + q(rc.getName()) + ", \"type\": " + q(typeName(rc.getGenericType())) + "}");
            }
            b.append(", \"components\": [").append(String.join(", ", comps)).append("]");
        }
        List<String> methods = new ArrayList<>();
        for (Method m : sortedMethods(c)) {
            if (c.isRecord() && m.getParameterCount() == 0 && isComponent(c, m.getName())) {
                continue;
            }
            List<String> params = new ArrayList<>();
            var ps = m.getParameters();
            for (int i = 0; i < ps.length; i++) {
                params.add("{\"name\": " + q(ps[i].getName()) + ", \"type\": " + q(typeName(m.getGenericParameterTypes()[i])) + "}");
            }
            methods.add("      {\"name\": " + q(m.getName()) + ", \"params\": [" + String.join(", ", params) + "], \"returns\": "
                    + q(typeName(m.getGenericReturnType())) + ", \"default\": " + m.isDefault() + ", \"static\": "
                    + Modifier.isStatic(m.getModifiers())
                    + (m.isAnnotationPresent(dev.danielstephenson.arbor.api.Experimental.class) ? ", \"experimental\": true" : "") + "}");
        }
        if (!methods.isEmpty()) {
            b.append(", \"methods\": [\n").append(String.join(",\n", methods)).append("\n    ]");
        }
        return b.append("}").toString();
    }

    private static boolean isComponent(Class<?> c, String name) {
        for (RecordComponent rc : c.getRecordComponents()) {
            if (rc.getName().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** A neutral type name: api types by simple name, java.* types by simple name, generics as {@code List<Foo>}. */
    static String typeName(Type t) {
        if (t instanceof Class<?> c) {
            return c.isArray() ? typeName(c.getComponentType()) + "[]" : c.getSimpleName();
        }
        if (t instanceof ParameterizedType p) {
            List<String> args = new ArrayList<>();
            for (Type a : p.getActualTypeArguments()) {
                args.add(typeName(a));
            }
            return typeName(p.getRawType()) + "<" + String.join(", ", args) + ">";
        }
        return t.getTypeName().replaceAll("[a-z]+(\\.[a-z]+)*\\.", "");
    }

    private static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                default -> b.append(ch);
            }
        }
        return b.append('"').toString();
    }
}
