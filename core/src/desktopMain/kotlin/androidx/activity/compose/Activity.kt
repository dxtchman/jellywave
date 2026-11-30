package androidx.activity.compose

import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/**
 * Desktop stand-in for Android's back handling: the innermost enabled handler gets Escape (and the mouse's back
 * button). The window calls [BackDispatcher.back].
 */
object BackDispatcher {
    internal class Entry(var enabled: Boolean, var onBack: () -> Unit)
    internal val stack = mutableStateListOf<Entry>()

    /** True if a handler took it. */
    fun back(): Boolean {
        val e = stack.lastOrNull { it.enabled } ?: return false
        e.onBack()
        return true
    }
}

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val current = rememberUpdatedState(onBack)
    val entry = remember { BackDispatcher.Entry(enabled) { current.value() } }
    entry.enabled = enabled
    DisposableEffect(entry) {
        BackDispatcher.stack.add(entry)
        onDispose { BackDispatcher.stack.remove(entry) }
    }
}

class ManagedActivityResultLauncher<I, O>(private val contract: ActivityResultContract<I, O>, private val onResult: (O) -> Unit) {
    fun launch(input: I) { contract.run(input, onResult) }
}

/** Desktop stand-in: file pickers open the desktop's own dialogs; permissions are simply granted. */
@Composable
fun <I, O> rememberLauncherForActivityResult(contract: ActivityResultContract<I, O>, onResult: (O) -> Unit): ManagedActivityResultLauncher<I, O> {
    val cb = rememberUpdatedState(onResult)
    return remember(contract) { ManagedActivityResultLauncher(contract) { cb.value(it) } }
}
