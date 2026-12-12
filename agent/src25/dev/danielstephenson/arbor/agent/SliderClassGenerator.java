package dev.danielstephenson.arbor.agent;

import static java.lang.constant.ConstantDescs.CD_Object;
import static java.lang.constant.ConstantDescs.CD_double;
import static java.lang.constant.ConstantDescs.CD_int;
import static java.lang.constant.ConstantDescs.CD_void;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.AccessFlag;
import java.util.function.Consumer;

/**
 * Generates the slider class of the UI tree: the game's {@code AbstractSliderButton} is abstract
 * ({@code updateMessage()} and {@code applyValue()}), and mods cannot subclass game types, so the agent writes the
 * subclass itself, forwarding to two {@link Consumer}s (JDK types only):
 *
 * <pre>
 * package net.minecraft.client.gui.components;
 * public final class ArborSlider extends AbstractSliderButton {
 *     private final Consumer onMessage, onApply;
 *     public ArborSlider(int x, int y, int w, int h, Component message, double value, Consumer onMessage, Consumer onApply) {
 *         this.onMessage = onMessage; this.onApply = onApply;   // before super(): the super constructor calls updateMessage()
 *         super(x, y, w, h, message, value);
 *     }
 *     protected void updateMessage() { onMessage.accept(this); }
 *     protected void applyValue()    { onApply.accept(this); }
 *     public double arborValue()      { return this.value; }               // the protected field, 0..1
 *     public void arborRaw(double v)  { this.value = v; }                  // set it without the callbacks
 *     public void arborSet(double v)  { this.setValue(v); }                // protected setValue: clamps, applyValue, updateMessage
 * }
 * </pre>
 *
 * {@code TransformCheck} runs the JDK verifier on these bytes against the real client jar.
 */
public final class SliderClassGenerator {
    public static final String NAME = "net.minecraft.client.gui.components.ArborSlider";
    static final String SUPER = "net.minecraft.client.gui.components.AbstractSliderButton";

    private SliderClassGenerator() {}

    /** The class file bytes of {@link #NAME}. */
    public static byte[] bytes() {
        ClassDesc self = ClassDesc.of(NAME);
        ClassDesc sup = ClassDesc.of(SUPER);
        ClassDesc component = ClassDesc.of(ScreenClassGenerator.COMPONENT);
        ClassDesc consumer = ClassDesc.of(Consumer.class.getName());
        MethodTypeDesc superInit = MethodTypeDesc.of(CD_void, CD_int, CD_int, CD_int, CD_int, component, CD_double);
        MethodTypeDesc accept = MethodTypeDesc.of(CD_void, CD_Object);
        return ClassFile.of().build(self, (ClassBuilder cb) -> {
            cb.withFlags(AccessFlag.PUBLIC, AccessFlag.FINAL, AccessFlag.SUPER);
            cb.withSuperclass(sup);
            cb.withField("onMessage", consumer, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
            cb.withField("onApply", consumer, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
            // slots: 0 this, 1..4 x y w h, 5 message, 6-7 value (double), 8 onMessage, 9 onApply
            cb.withMethodBody("<init>", MethodTypeDesc.of(CD_void, CD_int, CD_int, CD_int, CD_int, component, CD_double,
                    consumer, consumer), ClassFile.ACC_PUBLIC, b -> b
                    .aload(0).aload(8).putfield(self, "onMessage", consumer)
                    .aload(0).aload(9).putfield(self, "onApply", consumer)
                    .aload(0).iload(1).iload(2).iload(3).iload(4).aload(5).dload(6)
                    .invokespecial(sup, "<init>", superInit)
                    .return_());
            cb.withMethodBody("updateMessage", MethodTypeDesc.of(CD_void), ClassFile.ACC_PROTECTED, b -> b
                    .aload(0).getfield(self, "onMessage", consumer).aload(0)
                    .invokeinterface(consumer, "accept", accept).return_());
            cb.withMethodBody("applyValue", MethodTypeDesc.of(CD_void), ClassFile.ACC_PROTECTED, b -> b
                    .aload(0).getfield(self, "onApply", consumer).aload(0)
                    .invokeinterface(consumer, "accept", accept).return_());
            cb.withMethodBody("arborValue", MethodTypeDesc.of(CD_double), ClassFile.ACC_PUBLIC, b -> b
                    .aload(0).getfield(sup, "value", CD_double).dreturn());
            cb.withMethodBody("arborRaw", MethodTypeDesc.of(CD_void, CD_double), ClassFile.ACC_PUBLIC, b -> b
                    .aload(0).dload(1).putfield(sup, "value", CD_double).return_());
            cb.withMethodBody("arborSet", MethodTypeDesc.of(CD_void, CD_double), ClassFile.ACC_PUBLIC, b -> b
                    .aload(0).dload(1).invokevirtual(sup, "setValue", MethodTypeDesc.of(CD_void, CD_double)).return_());
        });
    }
}
