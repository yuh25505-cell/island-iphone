package com.island.phone.data.db.wallet

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface WalletDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAccount(account: WalletAccountEntity)

    @Query("SELECT * FROM wallet_accounts WHERE ownerType = :type AND ownerId = :id")
    suspend fun account(type: Int, id: Long): WalletAccountEntity?

    @Query("UPDATE wallet_accounts SET balanceCents = balanceCents + :delta WHERE ownerType = :type AND ownerId = :id")
    suspend fun addBalance(type: Int, id: Long, delta: Long)

    @Query("UPDATE wallet_accounts SET balanceCents = 0 WHERE ownerType = :type AND ownerId = :id")
    suspend fun zeroBalance(type: Int, id: Long)

    @Query("UPDATE wallet_accounts SET payHash = :hash, paySalt = :salt WHERE ownerType = :type AND ownerId = :id")
    suspend fun setPay(type: Int, id: Long, hash: String, salt: String)

    @Query("UPDATE wallet_accounts SET economy = :economy WHERE ownerType = :type AND ownerId = :id")
    suspend fun setEconomy(type: Int, id: Long, economy: String)

    @Insert
    suspend fun insertFlow(flow: WalletFlowEntity): Long

    @Update
    suspend fun updateFlow(flow: WalletFlowEntity)

    @Query("DELETE FROM wallet_flows WHERE id = :id")
    suspend fun deleteFlow(id: Long): Int

    @Query("SELECT * FROM wallet_flows WHERE ownerType = :type AND ownerId = :id ORDER BY createdAt DESC, id DESC")
    suspend fun flows(type: Int, id: Long): List<WalletFlowEntity>

    @Query("DELETE FROM wallet_flows WHERE ownerType = :type AND ownerId = :id")
    suspend fun clearFlows(type: Int, id: Long)

    @Insert
    suspend fun insertSource(source: WalletSourceEntity): Long

    @Update
    suspend fun updateSource(source: WalletSourceEntity)

    @Query("DELETE FROM wallet_sources WHERE id = :id")
    suspend fun deleteSource(id: Long)

    @Query("SELECT * FROM wallet_sources WHERE ownerType = :type AND ownerId = :id ORDER BY createdAt ASC, id ASC")
    suspend fun sources(type: Int, id: Long): List<WalletSourceEntity>

    @Query("DELETE FROM wallet_sources WHERE ownerType = :type AND ownerId = :id")
    suspend fun clearSources(type: Int, id: Long)

    // 人设、角色删掉后，跟着清掉它们的钱包
    @Query("DELETE FROM wallet_accounts WHERE (ownerType = 0 AND ownerId NOT IN (SELECT id FROM user_personas)) OR (ownerType = 1 AND ownerId NOT IN (SELECT id FROM characters))")
    suspend fun dropOrphanAccounts()

    @Query("DELETE FROM wallet_flows WHERE (ownerType = 0 AND ownerId NOT IN (SELECT id FROM user_personas)) OR (ownerType = 1 AND ownerId NOT IN (SELECT id FROM characters))")
    suspend fun dropOrphanFlows()

    @Query("DELETE FROM wallet_sources WHERE (ownerType = 0 AND ownerId NOT IN (SELECT id FROM user_personas)) OR (ownerType = 1 AND ownerId NOT IN (SELECT id FROM characters))")
    suspend fun dropOrphanSources()
}
