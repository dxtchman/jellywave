package kotlinx.coroutines

import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * runBlocking in a browser: the block runs right away, and its result comes back if it finishes without having to
 * wait. A block that would have to wait (for the network, a delay) can't be waited for on the page's one thread, so
 * it's stopped and this throws (the PC code that does this already copes with failure).
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> runBlocking(context: CoroutineContext = EmptyCoroutineContext, block: suspend CoroutineScope.() -> T): T {
    val job = CoroutineScope(context.minusKey(kotlin.coroutines.ContinuationInterceptor) + Dispatchers.Unconfined)
        .async(start = CoroutineStart.UNDISPATCHED) { block() }
    if (job.isCompleted) return job.getCompleted()
    job.cancel()
    throw IllegalStateException("A browser can't wait for this")
}

/** An executor's dispatcher: in a browser, work runs on the page's one thread. */
class BrowserExecutorDispatcher internal constructor() : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) = Dispatchers.Default.dispatch(context, block)
    fun close() {}
}

fun java.util.concurrent.Executor.asCoroutineDispatcher(): BrowserExecutorDispatcher = BrowserExecutorDispatcher()
fun java.util.concurrent.ExecutorService.asCoroutineDispatcher(): BrowserExecutorDispatcher = BrowserExecutorDispatcher()
