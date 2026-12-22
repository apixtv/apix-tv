package com.apix.theme.core

/** Deterministic variant selection: screen variants first-match; node variants merge in order. */
object ThemeSelection {
    fun root(screen: ThemeScreen, env: ThemeEnvironment, data: ThemeDataScope, available: (String) -> Boolean): ThemeNode =
        screen.variants.firstOrNull { ThemeConditions.eval(it.first, env, data, available) }?.second ?: screen.root

    fun props(node: ThemeNode, env: ThemeEnvironment, data: ThemeDataScope, available: (String) -> Boolean): Map<String, Any?> {
        if (node.variants.isEmpty()) return node.props
        var out = node.props
        for (v in node.variants) if (ThemeConditions.eval(v.condition, env, data, available)) out = out + v.props
        return out
    }
}
