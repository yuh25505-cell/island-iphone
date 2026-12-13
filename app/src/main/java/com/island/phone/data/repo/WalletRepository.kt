package com.island.phone.data.repo

import androidx.room.withTransaction
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.character.PersonaEntity
import com.island.phone.data.db.wallet.WalletAccountEntity
import com.island.phone.data.db.wallet.WalletFlowEntity
import com.island.phone.data.db.wallet.WalletKind
import com.island.phone.data.db.wallet.WalletOwner
import com.island.phone.data.db.wallet.WalletSourceEntity
import com.island.phone.data.db.wallet.WalletStatus
import java.security.MessageDigest
import java.util.UUID

// 模型按人设算出来的钱包，金额都是「分」
class WalletDraft(
    val economy: String,
    val balanceCents: Long,
    val sources: List<DraftSource>,
    val flows: List<DraftFlow>,
)

class DraftSource(val name: String, val amountCents: Long, val cycle: String)

class DraftFlow(val title: String, val amountCents: Long, val daysAgo: Int)

// 钱包。改流水和改余额在同一个事务里做，余额永远等于流水总和
class WalletRepository(private val db: IslandDatabase) {
    private val dao get() = db.walletDao()

    suspend fun personas(): List<PersonaEntity> = db.personaDao().all()

    suspend fun roles(): List<CharacterEntity> = db.characterDao().allRoles()

    suspend fun cleanup() = db.withTransaction {
        dao.dropOrphanAccounts()
        dao.dropOrphanFlows()
        dao.dropOrphanSources()
    }

    suspend fun account(owner: WalletOwner): WalletAccountEntity {
        dao.insertAccount(WalletAccountEntity(owner.type, owner.id))
        return dao.account(owner.type, owner.id) ?: WalletAccountEntity(owner.type, owner.id)
    }

    suspend fun flows(owner: WalletOwner): List<WalletFlowEntity> = dao.flows(owner.type, owner.id)

    suspend fun sources(owner: WalletOwner): List<WalletSourceEntity> = dao.sources(owner.type, owner.id)

    // 写流水的统一入口（手动记账、以后的转账和美团订单都走它）
    suspend fun addFlow(
        owner: WalletOwner,
        amountCents: Long,
        kind: Int,
        title: String,
        note: String = "",
        createdAt: Long = System.currentTimeMillis(),
    ) {
        db.withTransaction {
            account(owner)
            insert(owner, amountCents, kind, title, note, createdAt)
        }
        WalletRevision.bump()
    }

    private suspend fun insert(owner: WalletOwner, cents: Long, kind: Int, title: String, note: String, at: Long) {
        dao.insertFlow(
            WalletFlowEntity(
                ownerType = owner.type,
                ownerId = owner.id,
                amountCents = cents,
                kind = kind,
                peerName = title,
                peerAvatar = "",
                status = WalletStatus.DONE,
                note = note,
                createdAt = at,
            ),
        )
        dao.addBalance(owner.type, owner.id, cents)
    }

    suspend fun updateFlow(old: WalletFlowEntity, amountCents: Long, title: String, note: String) {
        db.withTransaction {
            dao.updateFlow(old.copy(amountCents = amountCents, peerName = title, note = note))
            dao.addBalance(old.ownerType, old.ownerId, amountCents - old.amountCents)
        }
        WalletRevision.bump()
    }

    suspend fun deleteFlow(flow: WalletFlowEntity) {
        db.withTransaction {
            if (dao.deleteFlow(flow.id) > 0) dao.addBalance(flow.ownerType, flow.ownerId, -flow.amountCents)
        }
        WalletRevision.bump()
    }

    suspend fun saveSource(owner: WalletOwner, old: WalletSourceEntity?, name: String, cents: Long, cycle: String) {
        if (old == null) {
            dao.insertSource(
                WalletSourceEntity(
                    ownerType = owner.type,
                    ownerId = owner.id,
                    name = name,
                    amountCents = cents,
                    cycle = cycle,
                    createdAt = System.currentTimeMillis(),
                ),
            )
        } else {
            dao.updateSource(old.copy(name = name, amountCents = cents, cycle = cycle))
        }
        WalletRevision.bump()
    }

    suspend fun deleteSource(source: WalletSourceEntity) {
        dao.deleteSource(source.id)
        WalletRevision.bump()
    }

    suspend fun setPassword(owner: WalletOwner, pin: String) {
        account(owner)
        val salt = UUID.randomUUID().toString()
        dao.setPay(owner.type, owner.id, hash(salt, pin), salt)
        WalletRevision.bump()
    }

    suspend fun clearPassword(owner: WalletOwner) {
        dao.setPay(owner.type, owner.id, "", "")
        WalletRevision.bump()
    }

    suspend fun checkPassword(owner: WalletOwner, pin: String): Boolean {
        val account = account(owner)
        return account.payHash.isEmpty() || account.payHash == hash(account.paySalt, pin)
    }

    private fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray())
            .joinToString("") { "%02x".format(it) }

    // 按人设重新生成：这个角色原来的钱包内容整份换掉。开头补一笔「原有结余」，让余额对得上
    suspend fun replace(owner: WalletOwner, draft: WalletDraft) {
        db.withTransaction {
            account(owner)
            dao.clearFlows(owner.type, owner.id)
            dao.clearSources(owner.type, owner.id)
            dao.zeroBalance(owner.type, owner.id)
            dao.setEconomy(owner.type, owner.id, draft.economy)
            val now = System.currentTimeMillis()
            draft.sources.forEachIndexed { index, s ->
                dao.insertSource(
                    WalletSourceEntity(
                        ownerType = owner.type,
                        ownerId = owner.id,
                        name = s.name,
                        amountCents = s.amountCents,
                        cycle = s.cycle,
                        createdAt = now + index,
                    ),
                )
            }
            val oldest = (draft.flows.maxOfOrNull { it.daysAgo } ?: 0) + 1
            val opening = draft.balanceCents - draft.flows.sumOf { it.amountCents }
            if (opening != 0L) insert(owner, opening, WalletKind.ADJUST, "原有结余", "", now - oldest * DAY)
            draft.flows.forEach { f ->
                val kind = if (f.amountCents > 0) WalletKind.INCOME else WalletKind.EXPENSE
                insert(owner, f.amountCents, kind, f.title, "", now - f.daysAgo * DAY)
            }
        }
        WalletRevision.bump()
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
