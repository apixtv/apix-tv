package com.apix.app.theme

import com.apix.theme.core.ThemeNode
import com.apix.theme.core.ThemePackage

/** Answers "does this themed screen ever read data path X?" (bindings, conditions, repeats). */
object ThemeBindingsScan {
    fun usesPath(pkg: ThemePackage, screenId: String, path: String): Boolean {
        val screen = pkg.screens[screenId] ?: return false
        fun anyRef(v: Any?): Boolean = when (v) {
            is String -> v.contains(path)
            is Map<*, *> -> v.values.any(::anyRef) || v.keys.any { it is String && it.contains(path) }
            is List<*> -> v.any(::anyRef)
            else -> false
        }
        fun node(n: ThemeNode): Boolean =
            anyRef(n.props) || anyRef(n.condition) || (n.repeat?.toString()?.contains(path) == true) ||
                n.variants.any { it.toString().contains(path) } || n.children.any(::node)
        return screen.variants.any { (cond, root) -> anyRef(cond) || node(root) } || node(screen.root)
    }
}
