package com.lagradost.cloudstream3.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.AllLanguagesName
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.logError

/** APiX: trimmed to what the plugin engine actually uses. */
object AppContextUtils {
    fun Context.getApiProviderLangSettings(): HashSet<String> {
        val settingsManager = PreferenceManager.getDefaultSharedPreferences(this)
        val hashSet = hashSetOf(AllLanguagesName)
        val list = settingsManager.getStringSet(getString(R.string.provider_lang_key), hashSet)
        if (list.isNullOrEmpty()) return hashSet
        return list.toHashSet()
    }

    fun Context.isRtl(): Boolean =
        resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

    fun Context.openBrowser(url: String) {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            logError(e)
        }
    }
}
