package apincer.android.mmate.update

import android.content.Context
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable

/** Play build: Google Play updates the app, and its policy forbids any other way. */
object AppUpdates {
    val settingsCard: (@Composable ColumnScope.() -> Unit)? = null

    @JvmStatic
    fun onAppVisible(context: Context) = Unit

    @Composable
    fun isUpdateWaiting(): Boolean = false
}
