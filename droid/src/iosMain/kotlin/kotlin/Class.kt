package kotlin

import kotlin.reflect.KClass

/**
 * java.lang.Class as the app's `Foo::class.java` needs it (getSystemService(Foo::class.java), Foo::class.java.name).
 * Declared in `kotlin` so both the type and the `java` property resolve without an import, as they do on the JVM.
 */
class Class<T : Any> internal constructor(val kotlin: KClass<T>) {
    val name: String get() = kotlin.qualifiedName ?: kotlin.simpleName ?: "?"
    val simpleName: String get() = kotlin.simpleName ?: "?"
    fun getName(): String = name
    fun getSimpleName(): String = simpleName
    override fun equals(other: Any?): Boolean = other is Class<*> && other.kotlin == kotlin
    override fun hashCode(): Int = kotlin.hashCode()
    override fun toString(): String = "class $name"
}

val <T : Any> KClass<T>.java: Class<T> get() = Class(this)
