package dev.danielstephenson.arbor.agent;

import static java.lang.constant.ConstantDescs.CD_Object;
import static java.lang.constant.ConstantDescs.CD_int;
import static java.lang.constant.ConstantDescs.CD_String;
import static java.lang.constant.ConstantDescs.CD_boolean;
import static java.lang.constant.ConstantDescs.CD_float;
import static java.lang.constant.ConstantDescs.CD_void;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Injects {@code ArborBridge.fire(event, subject)} (or {@code cancel(...)}) calls at the {@link HookPoint}s, using the JDK's
 * own class-file API ({@code java.lang.classfile}, final since Java 24). No third-party bytecode
 * library. Needs Java 25 to compile and run, which Minecraft 26.x requires anyway.
 *
 * <p>Fails open: if a class cannot be transformed, the error is logged and the class loads unchanged.
 */
public final class HookTransformer implements ClassFileTransformer {
    private static final ClassDesc BRIDGE = ClassDesc.of("dev.danielstephenson.arbor.bridge.ArborBridge");
    private static final MethodTypeDesc FIRE = MethodTypeDesc.of(CD_void, CD_String, CD_Object);
    private static final MethodTypeDesc FIRE_IF_TRUE = MethodTypeDesc.of(CD_void, CD_boolean, CD_String, CD_Object);
    private static final MethodTypeDesc FIRE2 = MethodTypeDesc.of(CD_void, CD_String, CD_Object, CD_Object);
    private static final MethodTypeDesc FIRE2_IF_TRUE =
            MethodTypeDesc.of(CD_void, CD_boolean, CD_String, CD_Object, CD_Object);
    private static final MethodTypeDesc CANCEL_AMOUNT =
            MethodTypeDesc.of(CD_boolean, CD_String, CD_Object, CD_Object, CD_float);
    private static final MethodTypeDesc FIRE_RESULT = MethodTypeDesc.of(CD_void, CD_Object, CD_String, CD_Object);
    private static final ClassDesc FUNCTION = ClassDesc.of("java.util.function.Function");
    private static final MethodTypeDesc WRAP = MethodTypeDesc.of(FUNCTION, FUNCTION, CD_String);
    private static final MethodTypeDesc REWRITE = MethodTypeDesc.of(CD_Object.arrayType(), CD_String, CD_Object.arrayType());
    private static final MethodTypeDesc GATE =
            MethodTypeDesc.of(CD_int, CD_int, CD_String, CD_Object, CD_Object);
    private static final MethodTypeDesc CANCEL = MethodTypeDesc.of(CD_boolean, CD_String, CD_Object, CD_Object);

    private final Map<String, List<HookPoint>> byOwner;

    public HookTransformer(List<HookPoint> hooks) {
        this.byOwner = hooks.stream().collect(Collectors.groupingBy(HookPoint::owner));
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> redefining,
                            ProtectionDomain domain, byte[] bytes) {
        List<HookPoint> hooks = byOwner.get(className);
        if (hooks == null) {
            return null;
        }
        try {
            // Stack maps are regenerated, which needs the game's class hierarchy: read it as
            // resources from the game's own loader (no class loading happens here).
            ClassHierarchyResolver resolver = ClassHierarchyResolver.defaultResolver()
                    .orElse(ClassHierarchyResolver.ofResourceParsing(loader));
            ClassFile cf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(resolver));
            ClassModel model = cf.parse(bytes);
            List<HookPoint> applied = new ArrayList<>();
            byte[] out = cf.transformClass(model, ClassTransform.ofStateful(() -> (cb, element) -> {
                List<HookPoint> here = element instanceof MethodModel m ? find(hooks, m) : List.of();
                if (here.isEmpty()) {
                    cb.with(element);
                } else {
                    MethodModel m = (MethodModel) element;
                    ClassDesc returns = m.methodTypeSymbol().returnType();
                    cb.transformMethod(m, MethodTransform.transformingCode(codeFor(className, here, returns, applied)));
                }
            }));
            for (HookPoint h : hooks) {
                String where = h.owner().replace('/', '.') + "." + h.method() + h.descriptor();
                ModLoader.log((applied.contains(h) ? "hooked " : "HOOK MISSING (game changed?) ")
                        + where + " -> " + h.event());
            }
            return out;
        } catch (Throwable t) {
            ModLoader.log("could not transform " + className + ", loading it unchanged: " + t);
            return null;
        }
    }

    private static List<HookPoint> find(List<HookPoint> hooks, MethodModel m) {
        List<HookPoint> found = new ArrayList<>();
        for (HookPoint h : hooks) {
            if (m.methodName().equalsString(h.method()) && m.methodType().equalsString(h.descriptor())) {
                found.add(h);
            }
        }
        return found;
    }

    /**
     * All hooks of one method. At the start: cancellable checks first (so a cancelled action fires
     * no other hook), then ENTRY hooks. A hook counts as applied once its code was emitted.
     */
    private static CodeTransform codeFor(String className, List<HookPoint> hooks, ClassDesc returns,
                                         List<HookPoint> applied) {
        return new CodeTransform() {
            private int indys;

            @Override
            public void atStart(CodeBuilder b) {
                for (HookPoint hook : hooks) {
                    if (hook.at() == HookPoint.At.REWRITE_ARGS) {
                        rewriteArgs(b, hook);
                        applied.add(hook);
                    }
                }
                for (HookPoint hook : hooks) {
                    if (hook.at() == HookPoint.At.CANCEL_ENTRY || hook.at() == HookPoint.At.CANCEL_ENTRY_FLOAT
                            || hook.at() == HookPoint.At.CANCEL_ENTRY_SLOTS) {
                        cancel(b, hook, returns);
                        applied.add(hook);
                    }
                }
                for (HookPoint hook : hooks) {
                    if (hook.at() == HookPoint.At.ENTRY) {
                        fire(b, hook);
                        applied.add(hook);
                    }
                }
            }

            @Override
            public void accept(CodeBuilder b, CodeElement e) {
                for (HookPoint hook : hooks) {
                    if (e instanceof ReturnInstruction r) {
                        if (hook.at() == HookPoint.At.OBJECT_RETURN && r.opcode() == Opcode.ARETURN) {
                            b.dup(); // keep the returned object for the areturn
                            b.ldc(hook.event());
                            if (two(hook)) {
                                b.aload(hook.secondSlot());
                            } else {
                                b.aconst_null();
                            }
                            b.invokestatic(BRIDGE, "fireResult", FIRE_RESULT);
                            applied.add(hook);
                        }
                        if (hook.at() == HookPoint.At.VOID_RETURN && r.opcode() == Opcode.RETURN) {
                            fire(b, hook);
                            applied.add(hook);
                        } else if (hook.at() == HookPoint.At.TRUE_RETURN && r.opcode() == Opcode.IRETURN) {
                            b.dup(); // keep the method's result for the ireturn
                            pushArgs(b, hook);
                            b.invokestatic(BRIDGE, "fireIfTrue", two(hook) ? FIRE2_IF_TRUE : FIRE_IF_TRUE);
                            applied.add(hook);
                        }
                    } else if (e instanceof InvokeInstruction i && hook.at() == HookPoint.At.BEFORE_CALL
                            && calls(i, hook.call(), className)) {
                        // The call's own arguments are already on the stack; the bridge call leaves it as it was.
                        fire(b, hook);
                        applied.add(hook);
                    }
                }
                b.with(e);
                if (e instanceof InvokeInstruction i) {
                    for (HookPoint hook : hooks) {
                        if (hook.at() == HookPoint.At.GATE_CALL && gateMatches(i, hook, className)) {
                            gate(b, hook);
                            applied.add(hook);
                        }
                    }
                }
                if (e instanceof InvokeDynamicInstruction) {
                    int n = indys++;
                    for (HookPoint hook : hooks) {
                        if (hook.at() == HookPoint.At.WRAP_INDY && Integer.parseInt(hook.call().trim()) == n) {
                            // the Function the invokedynamic pushed is on the stack: hand it over, keep the answer
                            b.ldc(hook.event());
                            b.invokestatic(BRIDGE, "wrapFunction", WRAP);
                            applied.add(hook);
                        }
                    }
                }
            }
        };
    }

    /** {@code args = ArborBridge.rewriteArgs(event, {slot values}); slot = (Type) args[i]; ...} */
    private static void rewriteArgs(CodeBuilder b, HookPoint hook) {
        String[] parts = hook.call().split(",");
        b.ldc(hook.event());
        b.loadConstant(parts.length);
        b.anewarray(CD_Object);
        for (int i = 0; i < parts.length; i++) {
            b.dup();
            b.loadConstant(i);
            b.aload(Integer.parseInt(parts[i].substring(0, parts[i].indexOf(':')).trim()));
            b.aastore();
        }
        b.invokestatic(BRIDGE, "rewriteArgs", REWRITE);
        for (int i = 0; i < parts.length; i++) {
            b.dup();
            b.loadConstant(i);
            b.aaload();
            b.checkcast(ClassDesc.ofInternalName(parts[i].substring(parts[i].indexOf(':') + 1).trim()));
            b.astore(Integer.parseInt(parts[i].substring(0, parts[i].indexOf(':')).trim()));
        }
        b.pop();
    }

    /** {@code call} is a method name on the hooked class, or {@code owner/internal/Name.method} for another class. */
    private static boolean calls(InvokeInstruction i, String call, String className) {
        int dot = call.lastIndexOf('.');
        String owner = dot < 0 ? className : call.substring(0, dot);
        String name = dot < 0 ? call : call.substring(dot + 1);
        return i.name().equalsString(name) && i.owner().asInternalName().equals(owner);
    }

    /** GATE_CALL call = {@code owner.method[:descriptor]#slots}: does this invoke match the method part? */
    private static boolean gateMatches(InvokeInstruction i, HookPoint hook, String className) {
        String target = hook.call().substring(0, hook.call().indexOf('#'));
        int colon = target.indexOf(':');
        if (colon >= 0 && !i.type().equalsString(target.substring(colon + 1))) {
            return false;
        }
        return calls(i, colon < 0 ? target : target.substring(0, colon), className);
    }

    /** The call's int result is on the stack: {@code result = ArborBridge.gate(result, event, subject, {slots})}. */
    private static void gate(CodeBuilder b, HookPoint hook) {
        b.ldc(hook.event());
        b.aload(hook.subjectSlot());
        pushSlots(b, hook.call().substring(hook.call().indexOf('#') + 1));
        b.invokestatic(BRIDGE, "gate", GATE);
    }

    private static void pushSlots(CodeBuilder b, String list) {
        String[] slots = list.isEmpty() ? new String[0] : list.split(",");
        b.loadConstant(slots.length);
        b.anewarray(CD_Object);
        for (int i = 0; i < slots.length; i++) {
            b.dup();
            b.loadConstant(i);
            b.aload(Integer.parseInt(slots[i].trim()));
            b.aastore();
        }
    }

    /** {@code if (ArborBridge.cancel(event, a, b)) return <default>;} */
    private static void cancel(CodeBuilder b, HookPoint hook, ClassDesc returns) {
        b.ldc(hook.event());
        b.aload(hook.subjectSlot());
        String returnField = hook.call();
        if (hook.at() == HookPoint.At.CANCEL_ENTRY_SLOTS) {
            // call = "slot,slot;returnField": the slots go into an Object[] as the second subject
            String[] parts = hook.call().split(";", 2);
            returnField = parts[1];
            pushSlots(b, parts[0]);
        } else if (two(hook)) {
            b.aload(hook.secondSlot());
        } else {
            b.aconst_null();
        }
        if (hook.at() == HookPoint.At.CANCEL_ENTRY_FLOAT) {
            b.fload(Integer.parseInt(hook.call()));
            b.invokestatic(BRIDGE, "cancelWithAmount", CANCEL_AMOUNT);
        } else {
            b.invokestatic(BRIDGE, "cancel", CANCEL);
        }
        Label proceed = b.newLabel();
        b.ifeq(proceed);
        switch (returns.descriptorString()) {
            case "V" -> b.return_();
            case "Z", "B", "C", "S", "I" -> {
                b.iconst_0();
                b.ireturn();
            }
            default -> {
                // An object: return the static field the hook names, "owner.NAME:descriptor".
                String f = returnField;
                if (f != null && f.startsWith("invoke:")) {
                    // "invoke:owner.name:descriptor": the result of a static method, e.g. OptionalInt.empty()
                    String call = f.substring("invoke:".length());
                    int colon = call.indexOf(':');
                    int dot = call.lastIndexOf('.', colon);
                    b.invokestatic(ClassDesc.ofInternalName(call.substring(0, dot)), call.substring(dot + 1, colon),
                            MethodTypeDesc.ofDescriptor(call.substring(colon + 1)));
                    b.areturn();
                    b.labelBinding(proceed);
                    return;
                }
                if (f == null || !f.contains(".") || !f.contains(":")) {
                    throw new IllegalArgumentException("CANCEL_ENTRY on an object method needs a return field: " + hook);
                }
                String owner = f.substring(0, f.lastIndexOf('.', f.indexOf(':')));
                String name = f.substring(owner.length() + 1, f.indexOf(':'));
                b.getstatic(ClassDesc.ofInternalName(owner), name, ClassDesc.ofDescriptor(f.substring(f.indexOf(':') + 1)));
                b.areturn();
            }
        }
        b.labelBinding(proceed);
    }

    private static void fire(CodeBuilder b, HookPoint hook) {
        pushArgs(b, hook);
        b.invokestatic(BRIDGE, "fire", two(hook) ? FIRE2 : FIRE);
    }

    private static void pushArgs(CodeBuilder b, HookPoint hook) {
        b.ldc(hook.event());
        if (hook.subjectSlot() == HookPoint.NONE) {
            // A static method with no object to pass (e.g. BuiltInRegistries.freeze): the subject is the
            // hooked class itself (a class constant, so the agent can reach the game's class loader).
            b.ldc(ClassDesc.ofInternalName(hook.owner()));
        } else {
            b.aload(hook.subjectSlot());
        }
        if (two(hook)) {
            b.aload(hook.secondSlot());
        }
    }

    private static boolean two(HookPoint hook) {
        return hook.secondSlot() != HookPoint.NONE;
    }
}
