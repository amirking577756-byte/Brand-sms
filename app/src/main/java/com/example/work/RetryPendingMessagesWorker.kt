package com.example.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.BrandSmsApp

class RetryPendingMessagesWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as BrandSmsApp).container
        val token = container.sessionStore.getToken()
        if (token.isNullOrBlank()) {
            return Result.success()
        }
        val allSucceeded = container.chatRepository.retryAllPending()
        return if (allSucceeded) Result.success() else Result.retry()
    }
}
