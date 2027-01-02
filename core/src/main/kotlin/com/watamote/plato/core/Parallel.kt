package com.watamote.plato.core

import java.util.concurrent.CompletableFuture
import java.util.stream.IntStream

/** Work shared between the cores of the phone. */
internal object Parallel {
    /** The results are in the same order as the tasks. */
    fun <T> map(count: Int, task: (Int) -> T): List<T> {
        if (count < 2) return List(count, task)
        val results = arrayOfNulls<Any?>(count)
        IntStream.range(0, count).parallel().forEach { results[it] = task(it) }
        @Suppress("UNCHECKED_CAST")
        return results.asList() as List<T>
    }

    /** Starts something that is needed a bit later; asking for the value waits for it. */
    fun <T> start(task: () -> T): Lazy<T> {
        val result = CompletableFuture.supplyAsync { task() }
        return lazy(LazyThreadSafetyMode.NONE) { result.join() }
    }
}
