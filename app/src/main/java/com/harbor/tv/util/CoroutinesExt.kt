package com.harbor.tv.util

import kotlinx.coroutines.CancellationException

/**
 * Cancellation-safe replacement for Kotlin's [runCatching] inside suspend functions.
 * Always rethrows [CancellationException] so structured concurrency is preserved.
 */
inline fun <R> suspendRunCatching(block: () -> R): Result<R> {
    return try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }
}
