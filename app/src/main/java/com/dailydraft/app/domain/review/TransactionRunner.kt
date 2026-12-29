package com.dailydraft.app.domain.review

interface TransactionRunner {
    suspend fun <T> runInTransaction(block: suspend () -> T): T

    companion object {
        val Direct: TransactionRunner =
            object : TransactionRunner {
                override suspend fun <T> runInTransaction(block: suspend () -> T): T = block()
            }
    }
}
