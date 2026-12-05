package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import com.apix.desktop.DesktopBack

/**
 * Desktop BackHandler: Escape / Backspace / mouse "back" button go to the innermost enabled
 * handler, exactly like the Android system back stack.
 */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val current = rememberUpdatedState(onBack)
    val enabledState = rememberUpdatedState(enabled)
    DisposableEffect(Unit) {
        val entry = DesktopBack.Entry({ enabledState.value }) { current.value() }
        DesktopBack.push(entry)
        onDispose { DesktopBack.remove(entry) }
    }
}
