package com.island.phone.data.db.wallet

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// 钱包是谁的：我的某个人设，或者某个角色。两边完全分开
data class WalletOwner(val type: Int, val id: Long) {
    companion object {
        const val PERSONA = 0
        const val CHARACTER = 1
    }
}

// 一个主人一行。余额按「分」存整数，是流水总和的缓存；payHash 为空表示没开支付密码；economy 是角色的家庭经济一句话
@Entity(tableName = "wallet_accounts", primaryKeys = ["ownerType", "ownerId"])
data class WalletAccountEntity(
    val ownerType: Int,
    val ownerId: Long,
    val balanceCents: Long = 0,
    val payHash: String = "",
    val paySalt: String = "",
    val economy: String = "",
)

// 一笔流水。amountCents 带正负：收入为正，支出为负；peerName 是名目或对象
@Entity(tableName = "wallet_flows", indices = [Index(value = ["ownerType", "ownerId", "createdAt"])])
data class WalletFlowEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerType: Int,
    val ownerId: Long,
    val amountCents: Long,
    val kind: Int,
    val peerName: String,
    val peerAvatar: String,
    val status: Int,
    val note: String,
    val createdAt: Long,
)

// 一项经济来源
@Entity(tableName = "wallet_sources", indices = [Index(value = ["ownerType", "ownerId"])])
data class WalletSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerType: Int,
    val ownerId: Long,
    val name: String,
    val amountCents: Long,
    val cycle: String,
    val createdAt: Long,
)

object WalletKind {
    const val ADJUST = 0
    const val TRANSFER = 1
    const val ORDER = 2
    const val INCOME = 3
    const val EXPENSE = 4
}

object WalletStatus {
    const val PENDING = 0
    const val RECEIVED = 1
    const val RETURNED = 2
    const val DONE = 3
}
