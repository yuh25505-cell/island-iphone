package com.island.phone.data.repo

import androidx.compose.runtime.mutableIntStateOf

// 钱包有变化（写了流水、余额变了）就加一，钱包页看到数字变了就重新读
object WalletRevision {
    val value = mutableIntStateOf(0)

    fun bump() {
        value.intValue += 1
    }
}
