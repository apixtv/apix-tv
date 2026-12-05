@file:Suppress("unused", "UNUSED_PARAMETER")
package androidx.lifecycle

import android.app.Application

/** Desktop AndroidViewModel: the shared ViewModels only need getApplication() + viewModelScope. */
open class AndroidViewModel(private val app: Application) : ViewModel() {
    @Suppress("UNCHECKED_CAST")
    fun <T : Application> getApplication(): T = app as T
}
