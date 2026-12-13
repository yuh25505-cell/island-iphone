package com.island.phone.data.db.wallet

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface WalletDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAccount(account: WalletAccountEntity)

    @Query("SELECT balanceCents FROM wallet_accounts WHERE id = $WALLET_ACCOUNT_ID")
    suspend fun balance(): Long?

    @Query("UPDATE wallet_accounts SET balanceCents = balanceCents + :delta WHERE id = $WALLET_ACCOUNT_ID")
    suspend fun addBalance(delta: Long)

    @Insert
    suspend fun insertFlow(flow: WalletFlowEntity): Long

    @Query("SELECT * FROM wallet_flows ORDER BY createdAt DESC, id DESC")
    suspend fun flows(): List<WalletFlowEntity>

    @Query("SELECT COALESCE(SUM(amountCents), 0) FROM wallet_flows")
    suspend fun flowSum(): Long
}
