package com.island.phone.data.repo

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.wallet.WalletAccountEntity
import com.island.phone.data.db.wallet.WalletFlowEntity
import com.island.phone.data.db.wallet.WalletKind
import com.island.phone.data.db.wallet.WalletStatus

// 钱包（P9-1e）。写流水只有 addFlow 这一个入口，转账、美团订单、手动调整都走它：
// 同一个事务里先写流水，再把余额加上同样的数，所以余额永远等于流水总和
class WalletRepository(private val db: IslandDatabase) {
    private val dao get() = db.walletDao()

    suspend fun balance(): Long {
        dao.insertAccount(WalletAccountEntity())
        return dao.balance() ?: 0L
    }

    suspend fun flows(): List<WalletFlowEntity> = dao.flows()

    suspend fun addFlow(
        amountCents: Long,
        kind: Int,
        peerName: String,
        peerAvatar: String = "",
        status: Int = WalletStatus.DONE,
        note: String = "",
    ): Long = db.withTransaction {
        dao.insertAccount(WalletAccountEntity())
        val id = dao.insertFlow(
            WalletFlowEntity(
                amountCents = amountCents,
                kind = kind,
                peerName = peerName,
                peerAvatar = peerAvatar,
                status = status,
                note = note,
                createdAt = System.currentTimeMillis(),
            ),
        )
        dao.addBalance(amountCents)
        WalletRevision.bump()
        id
    }

    // 手动调整余额：delta 为正是加，为负是减，写一笔「手动调整」流水
    suspend fun adjust(deltaCents: Long, name: String) {
        if (deltaCents == 0L) return
        addFlow(deltaCents, WalletKind.ADJUST, name)
    }
}
