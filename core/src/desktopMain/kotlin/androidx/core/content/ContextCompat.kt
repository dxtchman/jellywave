package androidx.core.content

import android.content.Context
import android.content.pm.PackageManager

/** Desktop stand-in: every permission is the user's own computer's, so it's granted. */
object ContextCompat {
    fun checkSelfPermission(ctx: Context, permission: String): Int = PackageManager.PERMISSION_GRANTED
}
