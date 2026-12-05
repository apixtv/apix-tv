@file:Suppress("unused", "UNUSED_PARAMETER")
package android.content.res

object Resources {
    val configuration = Configuration()
    val displayMetrics = android.util.DisplayMetrics()
}

class Configuration {
    var orientation: Int = ORIENTATION_LANDSCAPE
    var uiMode: Int = UI_MODE_TYPE_NORMAL
    var screenWidthDp: Int = 1280
    var screenHeightDp: Int = 800
    companion object {
        const val ORIENTATION_PORTRAIT = 1
        const val ORIENTATION_LANDSCAPE = 2
        const val UI_MODE_TYPE_MASK = 0x0f
        const val UI_MODE_TYPE_NORMAL = 0x01
        const val UI_MODE_TYPE_TELEVISION = 0x04
    }
}
