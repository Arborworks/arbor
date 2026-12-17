package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Side;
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
 * method now calls {@code ArborBridge}, and runs the JDK class-file verifier on the result. Nothing
 * is written to disk; the jar is only read.
 *
 * <p>The hook table is picked from the jar's version.json, as the agent does.
 * Usage: TransformCheck server|client &lt;jar&gt;... (for the server, the inner
 * META-INF/versions/26.3/server-26.3.jar; extra jars, e.g. libraries, help the hierarchy lookups).
 */
public final class TransformCheck {
    private static final ClassDesc BRIDGE = ClassDesc.of("dev.danielstephenson.arbor.bridge.ArborBridge");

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
            if (side == Side.CLIENT) {
                failures += checkGeneratedScreen(jar);
            }
        }
        System.out.println("TransformCheck " + args[0] + ": " + (failures == 0 ? "PASS" : failures + " FAILED"));
        if (failures > 0) {
            System.exit(1);
        }
    }

    /** Game members the client API reaches by reflection (class, method or field name, descriptor or null). */
    private static final String[][] CLIENT_NAMES = {
        {"net/minecraft/client/Options", "keyMappings", "[Lnet/minecraft/client/KeyMapping;"},
        {"net/minecraft/client/KeyMapping", "<init>",
            "(Ljava/lang/String;Lcom/mojang/blaze3d/platform/InputConstants$Type;ILnet/minecraft/client/KeyMapping$Category;)V"},
        {"net/minecraft/client/KeyMapping", "consumeClick", "()Z"},
        {"net/minecraft/client/KeyMapping", "isDown", "()Z"},
        {"net/minecraft/client/KeyMapping$Category", "register",
            "(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/KeyMapping$Category;"},
        {"net/minecraft/resources/Identifier", "fromNamespaceAndPath", null},
        {"net/minecraft/resources/Identifier", "toLanguageKey", "(Ljava/lang/String;)Ljava/lang/String;"},
        {"com/mojang/blaze3d/platform/InputConstants", "getKey", "(Ljava/lang/String;)Lcom/mojang/blaze3d/platform/InputConstants$Key;"},
        {"com/mojang/blaze3d/platform/InputConstants", "UNKNOWN", null},
        {"com/mojang/blaze3d/platform/InputConstants$Key", "getType", null},
        {"com/mojang/blaze3d/platform/InputConstants$Key", "getValue", "()I"},
        {"com/mojang/blaze3d/platform/InputConstants$Type", "KEYBOARD", null},
        {"net/minecraft/client/resources/language/ClientLanguage", "storage", "Ljava/util/Map;"},
        {"net/minecraft/client/Minecraft", "gui", "Lnet/minecraft/client/gui/Gui;"},
        {"net/minecraft/util/thread/BlockableEventLoop", "execute", "(Ljava/lang/Runnable;)V"},
        {"net/minecraft/client/Minecraft", "level", "Lnet/minecraft/client/multiplayer/ClientLevel;"},
        {"net/minecraft/client/Minecraft", "mouseHandler", "Lnet/minecraft/client/MouseHandler;"},
        {"net/minecraft/client/MouseHandler", "isLeftPressed", "()Z"},
        {"net/minecraft/client/MouseHandler", "isRightPressed", "()Z"},
        {"net/minecraft/client/MouseHandler", "isMiddlePressed", "()Z"},
        {"net/minecraft/network/chat/Component", "getString", "()Ljava/lang/String;"},
        {"net/minecraft/network/protocol/game/ClientboundPlayerInfoUpdatePacket", "newEntries", "()Ljava/util/List;"},
        {"net/minecraft/network/protocol/game/ClientboundPlayerInfoUpdatePacket$Entry", "profile",
            "()Lcom/mojang/authlib/GameProfile;"},
        {"net/minecraft/network/protocol/game/ClientboundPlayerInfoUpdatePacket$Entry", "profileId", "()Ljava/util/UUID;"},
        {"net/minecraft/network/protocol/game/ClientboundPlayerInfoRemovePacket", "profileIds", "()Ljava/util/List;"},
        {"net/minecraft/client/renderer/LevelRenderer", "collectPerFrameRenderThreadGizmos",
            "()Lnet/minecraft/gizmos/Gizmos$TemporaryCollection;"},
        {"net/minecraft/gizmos/Gizmos", "cuboid", "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/gizmos/GizmoStyle;)Lnet/minecraft/gizmos/GizmoProperties;"},
        {"net/minecraft/gizmos/Gizmos", "cuboid", "(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/gizmos/GizmoStyle;)Lnet/minecraft/gizmos/GizmoProperties;"},
        {"net/minecraft/gizmos/Gizmos", "line",
            "(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;IF)Lnet/minecraft/gizmos/GizmoProperties;"},
        {"net/minecraft/gizmos/Gizmos", "billboardText",
            "(Ljava/lang/String;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/gizmos/TextGizmo$Style;)Lnet/minecraft/gizmos/GizmoProperties;"},
        {"net/minecraft/gizmos/GizmoStyle", "stroke", "(IF)Lnet/minecraft/gizmos/GizmoStyle;"},
        {"net/minecraft/gizmos/GizmoStyle", "fill", "(I)Lnet/minecraft/gizmos/GizmoStyle;"},
        {"net/minecraft/gizmos/TextGizmo$Style", "forColorAndCentered", "(I)Lnet/minecraft/gizmos/TextGizmo$Style;"},
        {"net/minecraft/gizmos/TextGizmo$Style", "withScale", "(F)Lnet/minecraft/gizmos/TextGizmo$Style;"},
        {"net/minecraft/gizmos/GizmoProperties", "setAlwaysOnTop", "()Lnet/minecraft/gizmos/GizmoProperties;"},
        {"net/minecraft/world/phys/AABB", "<init>", "(DDDDDD)V"},
        {"net/minecraft/world/phys/Vec3", "<init>", "(DDD)V"},
        {"net/minecraft/core/BlockPos", "<init>", "(III)V"},
        {"net/minecraft/client/gui/Hud", "getChat", "()Lnet/minecraft/client/gui/components/ChatComponent;"},
        {"net/minecraft/client/gui/Gui", "hud", "Lnet/minecraft/client/gui/Hud;"},
        {"net/minecraft/client/gui/Gui", "setScreen", "(Lnet/minecraft/client/gui/screens/Screen;)V"},
        {"net/minecraft/client/gui/Gui", "screen", "()Lnet/minecraft/client/gui/screens/Screen;"},
        {"net/minecraft/client/gui/components/ChatComponent", "addClientSystemMessage",
            "(Lnet/minecraft/network/chat/Component;)V"},
        {"net/minecraft/client/gui/Hud", "setOverlayMessage", "(Lnet/minecraft/network/chat/Component;Z)V"},
        {"net/minecraft/client/gui/screens/Screen", "init", "()V"},
        {"net/minecraft/client/gui/screens/Screen", "addRenderableWidget", null},
        {"net/minecraft/client/gui/screens/Screen", "<init>", "(Lnet/minecraft/network/chat/Component;)V"},
        {"net/minecraft/client/gui/screens/Screen", "font", "Lnet/minecraft/client/gui/Font;"},
        {"net/minecraft/client/gui/screens/Screen", "width", "I"},
        {"net/minecraft/client/gui/screens/Screen", "height", "I"},
        {"net/minecraft/client/gui/Font", "lineHeight", "I"},
        {"net/minecraft/client/gui/Font", "width", "(Ljava/lang/String;)I"},
        {"net/minecraft/client/gui/components/StringWidget", "<init>",
            "(IIIILnet/minecraft/network/chat/Component;Lnet/minecraft/client/gui/Font;)V"},
        {"net/minecraft/client/gui/components/Button", "builder", null},
        {"net/minecraft/client/gui/components/Button$Builder", "bounds", null},
        {"net/minecraft/client/gui/components/Button$Builder", "build", null},
        {"net/minecraft/client/gui/screens/PauseScreen", "showsPauseMenu", "()Z"},
        {"net/minecraft/client/gui/screens/options/OptionsScreen", "init", "()V"},
        {"net/minecraft/client/gui/screens/Screen", "children", "()Ljava/util/List;"},
        {"net/minecraft/client/gui/components/AbstractWidget", "getX", "()I"},
        {"net/minecraft/client/gui/components/AbstractWidget", "getY", "()I"},
        {"net/minecraft/client/gui/components/AbstractWidget", "getWidth", "()I"},
        {"net/minecraft/client/gui/components/AbstractWidget", "getHeight", "()I"},
        {"net/minecraft/client/gui/components/AbstractWidget", "getMessage", "()Lnet/minecraft/network/chat/Component;"},
        {"net/minecraft/client/gui/components/AbstractWidget", "visible", "Z"},
        {"net/minecraft/network/chat/Component", "getString", "()Ljava/lang/String;"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "fill", "(IIIII)V"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "pose", "()Lorg/joml/Matrix3x2fStack;"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "guiWidth", "()I"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "guiHeight", "()I"},
        {"org/joml/Matrix3x2fStack", "pushMatrix", "()Lorg/joml/Matrix3x2fStack;"},
        {"org/joml/Matrix3x2fStack", "popMatrix", "()Lorg/joml/Matrix3x2fStack;"},
        {"org/joml/Matrix3x2f", "scale", "(FF)Lorg/joml/Matrix3x2f;"},
        {"org/joml/Matrix3x2f", "translate", "(FF)Lorg/joml/Matrix3x2f;"},
        {"org/joml/Matrix3x2f", "rotate", "(F)Lorg/joml/Matrix3x2f;"},
        {"net/minecraft/client/gui/screens/Screen", "extractRenderState", "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "fillGradient", "(IIIIII)V"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "outline", "(IIIII)V"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "text", "(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "item", "(Lnet/minecraft/world/item/ItemStack;II)V"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "enableScissor", "(IIII)V"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "disableScissor", "()V"},
        {"net/minecraft/client/gui/GuiGraphicsExtractor", "blit", null},
        {"net/minecraft/client/renderer/RenderPipelines", "GUI_TEXTURED", null},
        {"net/minecraft/client/gui/screens/inventory/InventoryScreen", "extractEntityInInventoryFollowsMouse",
            "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIIIIFFFLnet/minecraft/world/entity/LivingEntity;)V"},
        {"net/minecraft/client/Minecraft", "getInstance", "()Lnet/minecraft/client/Minecraft;"},
        {"net/minecraft/client/Minecraft", "player", null},
        {"net/minecraft/core/registries/BuiltInRegistries", "ITEM", null},
        {"net/minecraft/client/gui/components/Button$OnPress", "onPress",
            "(Lnet/minecraft/client/gui/components/Button;)V"},
        {"net/minecraft/client/gui/components/Checkbox", "builder", null},
        {"net/minecraft/client/gui/components/Checkbox$Builder", "selected", null},
        {"net/minecraft/client/gui/components/Checkbox$Builder", "onValueChange", null},
        {"net/minecraft/client/gui/components/Checkbox$Builder", "build", null},
        {"net/minecraft/client/gui/components/Checkbox$OnValueChange", "onValueChange", null},
        {"net/minecraft/client/gui/components/CycleButton", "builder", null},
        {"net/minecraft/client/gui/components/CycleButton$Builder", "withValues", null},
        {"net/minecraft/client/gui/components/CycleButton$Builder", "create", null},
        {"net/minecraft/client/gui/components/CycleButton$OnValueChange", "onValueChange", null},
        {"net/minecraft/client/gui/components/ItemDisplayWidget", "<init>", null},
        {"net/minecraft/client/gui/components/AbstractWidget", "active", "Z"},
        {"net/minecraft/client/gui/components/AbstractWidget", "setMessage", null},
        {"net/minecraft/client/gui/components/AbstractSliderButton", "setValue", "(D)V"},
        {"net/minecraft/network/chat/Component", "literal", "(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;"},
    };

    /**
     * The generated mod-screen class: verified by the JDK verifier against the real client jar (a hierarchy
     * lookup of {@code Screen}), plus every game name the client API calls by reflection must exist.
     * Returns the number of failures.
     */
    private static int checkGeneratedScreen(URLClassLoader jar) throws Exception {
        int failures = 0;
        byte[] bytes = ScreenClassGenerator.bytes();
        ClassHierarchyResolver resolver = ClassHierarchyResolver.defaultResolver()
                .orElse(ClassHierarchyResolver.ofResourceParsing(jar));
        ClassFile cf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(resolver));
        List<VerifyError> errors = cf.verify(bytes);
        ClassModel model = cf.parse(bytes);
        boolean shape = model.superclass().orElseThrow().asInternalName().equals("net/minecraft/client/gui/screens/Screen")
                && model.methods().stream().anyMatch(m -> m.methodName().equalsString("init") && m.methodType().equalsString("()V"))
                && model.methods().stream().anyMatch(m -> m.methodName().equalsString("<init>")
                        && m.methodType().equalsString("(Lnet/minecraft/network/chat/Component;)V"));
        System.out.println((errors.isEmpty() && shape ? "ok   " : "FAIL ") + "generated " + ScreenClassGenerator.NAME
                + " extends Screen, init() -> ArborBridge (" + errors.size() + " verify error(s))");
        errors.stream().limit(3).forEach(e -> System.out.println("     " + e.getMessage()));
        if (!errors.isEmpty() || !shape) {
            failures++;
        }
        byte[] sliderBytes = SliderClassGenerator.bytes();
        ClassFile sliderCf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(resolver.orElse(ClassHierarchyResolver.of(
                java.util.Set.of(), java.util.Map.of(
                        java.lang.constant.ClassDesc.of("net.minecraft.client.gui.components.ArborSlider"),
                        java.lang.constant.ClassDesc.of("net.minecraft.client.gui.components.AbstractSliderButton"))))));
        List<VerifyError> sliderErrors = sliderCf.verify(sliderBytes);
        boolean sliderShape = cf.parse(sliderBytes).superclass().orElseThrow().asInternalName()
                .equals("net/minecraft/client/gui/components/AbstractSliderButton");
        System.out.println((sliderErrors.isEmpty() && sliderShape ? "ok   " : "FAIL ") + "generated ArborSlider extends AbstractSliderButton ("
                + sliderErrors.size() + " verify error(s))");
        sliderErrors.stream().limit(3).forEach(e -> System.out.println("     " + e.getMessage()));
        if (!sliderErrors.isEmpty() || !sliderShape) {
            failures++;
        }
        int missing = 0;
        for (String[] n : CLIENT_NAMES) {
            ClassModel owner;
            try (var s = jar.getResourceAsStream(n[0] + ".class")) {
                owner = s == null ? null : ClassFile.of().parse(s.readAllBytes());
            }
            boolean found = owner != null && (owner.methods().stream().anyMatch(m -> m.methodName().equalsString(n[1])
                            && (n[2] == null || m.methodType().equalsString(n[2])))
                    || owner.fields().stream().anyMatch(f -> f.fieldName().equalsString(n[1])
                            && (n[2] == null || f.fieldType().equalsString(n[2]))));
            if (!found) {
                System.out.println("FAIL game name missing: " + n[0] + "." + n[1] + (n[2] == null ? "" : " " + n[2]));
                missing++;
            }
        }
        System.out.println((missing == 0 ? "ok   " : "FAIL ") + "client API reflection names: " + CLIENT_NAMES.length
                + " checked, " + missing + " missing");
        return failures + (missing == 0 ? 0 : 1);
    }

    /** The bridge method each kind of hook calls, so two hooks in one method are counted apart. */
    private static String bridgeMethod(HookPoint h) {
        return switch (h.at()) {
            case CANCEL_ENTRY, CANCEL_ENTRY_SLOTS -> "cancel";
            case CANCEL_ENTRY_FLOAT -> "cancelWithAmount";
            case OBJECT_RETURN -> "fireResult";
            case TRUE_RETURN -> "fireIfTrue";
            case WRAP_INDY -> "wrapFunction";
            case REWRITE_ARGS -> "rewriteArgs";
            case GATE_CALL -> "gate";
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
