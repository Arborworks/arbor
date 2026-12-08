package dev.danielstephenson.mclathe.agent;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reflection on game objects by name and argument count, with the lookups cached. Game classes are
 * reached through the class loader of a game object, so the agent has no compile-time dependency on
 * the game. Every name used is listed in docs/hooks.md (read with javap from the 26.3 jars).
 */
final class Reflect {
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();

    private Reflect() {}

    /** Calls a public method (instance, or static when {@code target} is a Class) whose parameters accept {@code args}. */
    static Object call(Object target, String name, Object... args) throws ReflectiveOperationException {
        boolean isStatic = target instanceof Class<?>;
        Class<?> type = isStatic ? (Class<?>) target : target.getClass();
        Method m = METHODS.get(key(type, name, args));
        if (m == null) {
            m = find(type, name, args, isStatic);
            METHODS.put(key(type, name, args), m);
        }
        try {
            return m.invoke(isStatic ? null : target, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r;
            }
            throw e;
        }
    }

    /** A new instance through the public constructor whose parameters accept {@code args}. */
    static Object create(Class<?> type, Object... args) throws ReflectiveOperationException {
        for (Constructor<?> c : type.getConstructors()) {
            if (accepts(c.getParameterTypes(), args)) {
                return c.newInstance(args);
            }
        }
        throw new NoSuchMethodException(type.getName() + ".<init>/" + args.length);
    }

    /** A game class, through the loader of a game object. */
    static Class<?> gameClass(Object gameObject, String name) throws ClassNotFoundException {
        return Class.forName(name, false, gameObject.getClass().getClassLoader());
    }

    private static String key(Class<?> type, String name, Object[] args) {
        StringBuilder k = new StringBuilder(type.getName()).append('#').append(name);
        for (Object a : args) {
            k.append(',').append(a == null ? "null" : a.getClass().getName());
        }
        return k.toString();
    }

    private static Method find(Class<?> type, String name, Object[] args, boolean isStatic) throws NoSuchMethodException {
        for (Method m : type.getMethods()) {
            if (m.getName().equals(name) && Modifier.isStatic(m.getModifiers()) == isStatic
                    && accepts(m.getParameterTypes(), args)) {
                // A public method declared in a non-public class (e.g. an inner implementation) needs this.
                m.trySetAccessible();
                return m;
            }
        }
        throw new NoSuchMethodException(type.getName() + "." + name + "/" + args.length);
    }

    private static boolean accepts(Class<?>[] params, Object[] args) {
        if (params.length != args.length) {
            return false;
        }
        for (int i = 0; i < params.length; i++) {
            Class<?> p = box(params[i]);
            if (args[i] == null ? params[i].isPrimitive() : !p.isInstance(args[i])) {
                return false;
            }
        }
        return true;
    }

    private static Class<?> box(Class<?> c) {
        if (!c.isPrimitive()) {
            return c;
        }
        return switch (c.getName()) {
            case "int" -> Integer.class;
            case "long" -> Long.class;
            case "double" -> Double.class;
            case "float" -> Float.class;
            case "boolean" -> Boolean.class;
            case "byte" -> Byte.class;
            case "short" -> Short.class;
            case "char" -> Character.class;
            default -> Void.class;
        };
    }
}
