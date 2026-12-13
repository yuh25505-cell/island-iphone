package com.island.phone.data.db.wallet

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// 钱包账户（P9-1e）：只有我有余额，整张表只有 id=1 这一行。余额按「分」存成整数，是流水总和的缓存，
// 每次写流水都在同一个事务里一起改，不会对不上
@Entity(tableName = "wallet_accounts")
data class WalletAccountEntity(
    @PrimaryKey val id: Long = WALLET_ACCOUNT_ID,
    val balanceCents: Long = 0,
)

const val WALLET_ACCOUNT_ID = 1L

// 一笔流水。amountCents 带正负：收入为正，支出为负；kind 见 WalletKind，status 见 WalletStatus；
// peerName、peerAvatar 记下写流水那一刻的对象名字和头像，之后对象改名、删除也不影响流水显示
@Entity(tableName = "wallet_flows", indices = [Index(value = ["createdAt"])])
data class WalletFlowEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountCents: Long,
    val kind: Int,
    val peerName: String,
    val peerAvatar: String,
    val status: Int,
    val note: String,
    val createdAt: Long,
)

object WalletKind {
    const val ADJUST = 0
    const val TRANSFER = 1
    const val ORDER = 2
}

object WalletStatus {
    const val PENDING = 0
    const val RECEIVED = 1
    const val RETURNED = 2
    const val DONE = 3
}
