// Paint.getShader() is a Java platform type on Android: `paint.shader.setLocalMatrix(m)` compiles there and throws if
// there is none. droid's `Paint.shader` is nullable, so the same call is made to compile (and throw) by this extension.
package kotlin

import android.graphics.Matrix
import android.graphics.Shader

fun Shader?.setLocalMatrix(matrix: Matrix?): Unit = (this ?: throw NullPointerException("paint has no shader")).setLocalMatrix(matrix)
