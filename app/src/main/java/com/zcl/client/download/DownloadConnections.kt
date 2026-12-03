package com.zcl.client.download

import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher

/** One worker pool per installer. All HTTP requests for that installer share it. */
internal fun downloadConnections(budget: Int) =
    Executors.newFixedThreadPool(budget.coerceIn(1, 128)).asCoroutineDispatcher()
