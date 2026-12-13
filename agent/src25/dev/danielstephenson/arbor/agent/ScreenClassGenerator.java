package dev.danielstephenson.arbor.agent;

import static java.lang.constant.ConstantDescs.CD_Object;
import static java.lang.constant.ConstantDescs.CD_float;
import static java.lang.constant.ConstantDescs.CD_int;
import static java.lang.constant.ConstantDescs.CD_String;
import static java.lang.constant.ConstantDescs.CD_void;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;

/**
 * Generates the one game class arbor adds on the client: a subclass of the game's {@code Screen} for
 * mod screens. Mods cannot subclass game types (the API is game-type-free), so the agent writes the
 * subclass itself, with the JDK's class-file API, and it only forwards:
 *
 * <pre>
 * package net.minecraft.client.gui.screens;
 * public final class ArborModScreen extends Screen {
 *     public ArborModScreen(Component title) { super(title); }       // Screen(Component) is protected
 *     protected void init() { ArborBridge.fire("screen_init", this); } // Screen.init() is protected, empty
 *     public void removed() { ArborBridge.fire("screen_removed", this); super.removed(); } // closed or replaced
 *     public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partial) {
 *         super.extractRenderState(g, mouseX, mouseY, partial);          // the widgets
 *         ArborBridge.fire("screen_draw", this, g);                       // canvases, onScreenDraw
 *     }
 * }
 * </pre>
 *
 * The widgets are added from the bridge handler ({@link ClientScreens}) by reflection. The class goes in
 * {@code Screen}'s package so it can be defined next to it ({@code Lookup.defineClass}).
 * {@code TransformCheck} defines nothing: it runs the JDK verifier on these bytes against the real client jar.
 */
public final class ScreenClassGenerator {
    public static final String NAME = "net.minecraft.client.gui.screens.ArborModScreen";
    static final String SCREEN = "net.minecraft.client.gui.screens.Screen";
    static final String COMPONENT = "net.minecraft.network.chat.Component";

    private static final ClassDesc BRIDGE = ClassDesc.of("dev.danielstephenson.arbor.bridge.ArborBridge");

    private ScreenClassGenerator() {}

    /** The class file bytes of {@link #NAME}. */
    public static byte[] bytes() {
        ClassDesc self = ClassDesc.of(NAME);
        ClassDesc screen = ClassDesc.of(SCREEN);
        ClassDesc component = ClassDesc.of(COMPONENT);
        ClassDesc extractor = ClassDesc.of("net.minecraft.client.gui.GuiGraphicsExtractor");
        return ClassFile.of().build(self, (ClassBuilder cb) -> {
            cb.withFlags(AccessFlag.PUBLIC, AccessFlag.FINAL, AccessFlag.SUPER);
            cb.withSuperclass(screen);
            cb.withMethodBody("<init>", MethodTypeDesc.of(CD_void, component), ClassFile.ACC_PUBLIC, b -> b
                    .aload(0)
                    .aload(1)
                    .invokespecial(screen, "<init>", MethodTypeDesc.of(CD_void, component))
                    .return_());
            cb.withMethodBody("init", MethodTypeDesc.of(CD_void), ClassFile.ACC_PROTECTED, b -> b
                    .ldc("screen_init")
                    .aload(0)
                    .invokestatic(BRIDGE, "fire", MethodTypeDesc.of(CD_void, CD_String, CD_Object))
                    .return_());
            cb.withMethodBody("removed", MethodTypeDesc.of(CD_void), ClassFile.ACC_PUBLIC, b -> b
                    .ldc("screen_removed")
                    .aload(0)
                    .invokestatic(BRIDGE, "fire", MethodTypeDesc.of(CD_void, CD_String, CD_Object))
                    .aload(0)
                    .invokespecial(screen, "removed", MethodTypeDesc.of(CD_void))
                    .return_());
            cb.withMethodBody("extractRenderState", MethodTypeDesc.of(CD_void, extractor, CD_int, CD_int, CD_float),
                    ClassFile.ACC_PUBLIC, b -> b
                    .aload(0)
                    .aload(1)
                    .iload(2)
                    .iload(3)
                    .fload(4)
                    .invokespecial(screen, "extractRenderState", MethodTypeDesc.of(CD_void, extractor, CD_int, CD_int, CD_float))
                    .ldc("screen_draw")
                    .aload(0)
                    .aload(1)
                    .invokestatic(BRIDGE, "fire", MethodTypeDesc.of(CD_void, CD_String, CD_Object, CD_Object))
                    .return_());
        });
    }
}
