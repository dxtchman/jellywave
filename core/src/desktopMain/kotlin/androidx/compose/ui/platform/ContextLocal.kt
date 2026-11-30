package androidx.compose.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf
import com.andy.jellywave.Library

/** Desktop stand-in: the app's [android.content.Context] (its folders and settings). */
val LocalContext = staticCompositionLocalOf<android.content.Context> { Library.app }
