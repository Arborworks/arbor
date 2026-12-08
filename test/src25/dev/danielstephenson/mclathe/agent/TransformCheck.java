package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.Side;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.List;

/**
 * Offline proof against a real game jar, without starting the game: for every hook in a table, reads
 * the target class from the jar, runs the real {@link HookTransformer} on it, checks that the hooked
 * method now calls {@code LatheBridge}, and runs the JDK class-file verifier on the result. Nothing
 * is written to disk; the jar is only read.
 *
 * <p>The hook table is picked from the jar's version.json, as the agent does.
 * Usage: TransformCheck server|client &lt;jar&gt;... (for the server, the inner
 * META-INF/versions/26.3/server-26.3.jar; extra jars, e.g. libraries, help the hierarchy lookups).
 */
public final class TransformCheck {
    private static final ClassDesc BRIDGE = ClassDesc.of("dev.danielstephenson.mclathe.bridge.LatheBridge");

    public static void main(String[] args) throws Exception {
        URL[] urls = new URL[args.length - 1];
        for (int i = 1; i < args.length; i++) {
            urls[i - 1] = Path.of(args[i]).toUri().toURL();
        }
        int failures = 0;
        try (URLClassLoader jar = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            // The same choice the agent makes: version.json in the game jar -> hook table.
            Side side = args[0].equals("client") ? Side.CLIENT : Side.SERVER;
            String version = GameVersion.read(jar).orElse(null);
            HookTables.Table table = HookTables.forVersion(version, side).orElse(null);
            if (table == null) {
                System.out.println("TransformCheck " + args[0] + ": FAIL, no hook table for game version " + version
                        + " (supported: " + HookTables.supported() + ")");
                System.exit(1);
                return;
            }
            System.out.println("game version " + version + " -> hook table " + table.name());
            List<HookPoint> hooks = table.hooks();
            HookTransformer transformer = new HookTransformer(hooks);
            for (HookPoint h : hooks) {
                String where = h.owner() + "." + h.method() + h.descriptor() + " -> " + h.event();
                byte[] in;
                try (var s = jar.getResourceAsStream(h.owner() + ".class")) {
                    if (s == null) {
                        System.out.println("FAIL class missing: " + where);
                        failures++;
                        continue;
                    }
                    in = s.readAllBytes();
                }
                byte[] out = transformer.transform(jar, h.owner(), null, null, in);
                if (out == null) {
                    System.out.println("FAIL not transformed: " + where);
                    failures++;
                    continue;
                }
                int calls = bridgeCalls(ClassFile.of().parse(out), h);
                ClassHierarchyResolver resolver = ClassHierarchyResolver.defaultResolver()
                        .orElse(ClassHierarchyResolver.ofResourceParsing(jar));
                List<VerifyError> errors = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(resolver)).verify(out);
                boolean ok = calls > 0 && errors.isEmpty();
                System.out.println((ok ? "ok   " : "FAIL ") + where + " (" + calls + " bridge call(s), "
                        + errors.size() + " verify error(s))");
                errors.stream().limit(3).forEach(e -> System.out.println("     " + e.getMessage()));
                if (!ok) {
                    failures++;
                }
            }
        }
        System.out.println("TransformCheck " + args[0] + ": " + (failures == 0 ? "PASS" : failures + " FAILED"));
        if (failures > 0) {
            System.exit(1);
        }
    }

    /** The bridge method each kind of hook calls, so two hooks in one method are counted apart. */
    private static String bridgeMethod(HookPoint h) {
        return switch (h.at()) {
            case CANCEL_ENTRY -> "cancel";
            case TRUE_RETURN -> "fireIfTrue";
            default -> "fire";
        };
    }

    private static int bridgeCalls(ClassModel model, HookPoint h) {
        int n = 0;
        for (MethodModel m : model.methods()) {
            if (m.methodName().equalsString(h.method()) && m.methodType().equalsString(h.descriptor())) {
                CodeModel code = m.code().orElseThrow();
                for (var e : code) {
                    if (e instanceof InvokeInstruction i && i.owner().asSymbol().equals(BRIDGE)
                            && i.name().equalsString(bridgeMethod(h))) {
                        n++;
                    }
                }
            }
        }
        return n;
    }
}
