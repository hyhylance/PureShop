package io.github.pureshop.core

import java.lang.reflect.Method

/** Safe reflection helpers for host application classes. */
object ReflectUtil {

    @JvmStatic
    fun findClass(cl: ClassLoader?, name: String?): Class<*>? {
        if (cl == null || name == null) return null
        return runCatching { Class.forName(name, false, cl) }.getOrNull()
    }

    @JvmStatic
    fun getFieldValue(target: Any?, name: String?): Any? {
        if (target == null || name == null) return null
        var cls: Class<*>? = target.javaClass
        while (cls != null && cls != Any::class.java) {
            try {
                val f = cls.getDeclaredField(name)
                f.isAccessible = true
                return f.get(target)
            } catch (_: NoSuchFieldException) {
                cls = cls.superclass
            } catch (_: Throwable) {
                return null
            }
        }
        return null
    }

    /** Finds the first non-static field whose declared type matches typeName (survives obfuscation). */
    @JvmStatic
    fun getFieldByType(target: Any?, typeName: String?): Any? {
        if (target == null || typeName == null) return null
        var cls: Class<*>? = target.javaClass
        while (cls != null && cls != Any::class.java) {
            for (f in cls.declaredFields) {
                if (f.type.name == typeName) {
                    runCatching {
                        f.isAccessible = true
                        return f.get(target)
                    }
                }
            }
            cls = cls.superclass
        }
        return null
    }

    @JvmStatic
    fun callNoArg(target: Any?, name: String?): Any? {
        if (target == null || name == null) return null
        return runCatching {
            val m = findMethod(target.javaClass, name) ?: return null
            m.isAccessible = true
            m.invoke(target)
        }.getOrNull()
    }

    @JvmStatic
    @Throws(Exception::class)
    fun call(target: Any, name: String, types: Array<Class<*>>, vararg args: Any?): Any? {
        val m = findMethod(target.javaClass, name, *types)
            ?: throw NoSuchMethodException("${target.javaClass.name}.$name")
        m.isAccessible = true
        return m.invoke(target, *args)
    }

    @JvmStatic
    fun findMethod(cls: Class<*>?, name: String, vararg types: Class<*>): Method? {
        var cur = cls
        while (cur != null && cur != Any::class.java) {
            try {
                return cur.getDeclaredMethod(name, *types)
            } catch (_: NoSuchMethodException) {
                cur = cur.superclass
            }
        }
        return null
    }

    @JvmStatic
    fun asString(v: Any?): String = v?.toString() ?: ""
}
