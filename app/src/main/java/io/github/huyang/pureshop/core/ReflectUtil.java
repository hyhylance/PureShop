package io.github.huyang.pureshop.core;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Safe reflection helpers for host Taobao MTOP classes. */
public final class ReflectUtil {
    private ReflectUtil() {}

    public static Class<?> findClass(ClassLoader cl, String name) {
        if (cl == null || name == null) return null;
        try {
            return Class.forName(name, false, cl);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Object getFieldValue(Object target, String name) {
        if (target == null || name == null) return null;
        Class<?> cls = target.getClass();
        while (cls != null && cls != Object.class) {
            try {
                Field f = cls.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException ignored) {
                cls = cls.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    /** Finds the first non-static field whose declared type matches typeName (survives obfuscation). */
    public static Object getFieldByType(Object target, String typeName) {
        if (target == null || typeName == null) return null;
        Class<?> cls = target.getClass();
        while (cls != null && cls != Object.class) {
            for (Field f : cls.getDeclaredFields()) {
                if (f.getType().getName().equals(typeName)) {
                    try {
                        f.setAccessible(true);
                        return f.get(target);
                    } catch (Throwable ignored) {
                    }
                }
            }
            cls = cls.getSuperclass();
        }
        return null;
    }

    public static Object callNoArg(Object target, String name) {
        if (target == null || name == null) return null;
        try {
            Method m = findMethod(target.getClass(), name);
            if (m == null) return null;
            m.setAccessible(true);
            return m.invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Object call(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = findMethod(target.getClass(), name, types);
        if (m == null) {
            throw new NoSuchMethodException(target.getClass().getName() + "." + name);
        }
        m.setAccessible(true);
        return m.invoke(target, args);
    }

    public static Method findMethod(Class<?> cls, String name, Class<?>... types) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                return cur.getDeclaredMethod(name, types);
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    public static String asString(Object v) {
        return v == null ? "" : String.valueOf(v);
    }
}
