package com.andy.jellywave

import okhttp3.Call
import okhttp3.Response

/**
 * Sends a request and waits for the answer. On the PC that's OkHttp's execute() (callers are already on an IO
 * thread); the web version has its own await() that lets the page carry on meanwhile. This folder (jvmonly/) is
 * left out of the web build.
 */
internal suspend fun Call.await(): Response = execute()
