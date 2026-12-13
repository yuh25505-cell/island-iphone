package com.island.phone.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.island.phone.data.db.character.CharacterDao
import com.island.phone.data.db.character.CharacterEntity
import com.island.phone.data.db.character.NpcBindingEntity
import com.island.phone.data.db.character.PersonaDao
import com.island.phone.data.db.character.PersonaEntity
import com.island.phone.data.db.character.RelationDao
import com.island.phone.data.db.character.RelationEntity
import com.island.phone.data.db.character.RelationPositionEntity
import com.island.phone.data.db.chat.ChatSettingsEntity
import com.island.phone.data.db.chat.ConversationDao
import com.island.phone.data.db.chat.ConversationEntity
import com.island.phone.data.db.memory.MemoryAccessGrantEntity
import com.island.phone.data.db.memory.MemoryAuxDao
import com.island.phone.data.db.memory.MemoryDao
import com.island.phone.data.db.memory.MemoryEmbeddingEntity
import com.island.phone.data.db.memory.MemoryFtsEntity
import com.island.phone.data.db.memory.MemoryLinkEntity
import com.island.phone.data.db.memory.MemoryRecallReceiptEntity
import com.island.phone.data.db.memory.MemoryRecordEntity
import com.island.phone.data.db.memory.MemorySourceEntity
import com.island.phone.data.db.memory.MemorySummaryEntity
import com.island.phone.data.db.memory.MemoryTaskEntity
import com.island.phone.data.db.memory.MemoryVersionEntity
import com.island.phone.data.db.memory.MemoryWatermarkEntity
import com.island.phone.data.db.preset.PresetDao
import com.island.phone.data.db.preset.PresetItemEntity
import com.island.phone.data.db.preset.PresetProfileEntity
import com.island.phone.data.db.preset.PromptSnapshotEntity
import com.island.phone.data.db.preset.WorldbookMountEntity
import com.island.phone.data.db.sticker.StickerDao
import com.island.phone.data.db.sticker.StickerEntity
import com.island.phone.data.db.sticker.StickerGroupEntity
import com.island.phone.data.db.wallet.WalletAccountEntity
import com.island.phone.data.db.wallet.WalletDao
import com.island.phone.data.db.wallet.WalletFlowEntity
import com.island.phone.data.db.wallet.WalletSourceEntity
import com.island.phone.data.db.worldbook.MIGRATION_10_11
import com.island.phone.data.db.worldbook.MIGRATION_11_12
import com.island.phone.data.db.worldbook.WorldbookDao
import com.island.phone.data.db.worldbook.WorldbookEntity
import com.island.phone.data.db.worldbook.WorldbookEntryEntity
import com.island.phone.data.db.worldbook.WorldbookShelfDao

const val DB_VERSION = 27
const val DB_NAME = "island.db"

@Database(
    entities = [
        MessageEntity::class,
        ChatSearchEntity::class,
        ConversationEntity::class,
        ChatSettingsEntity::class,
        StickerGroupEntity::class,
        StickerEntity::class,
        WalletAccountEntity::class,
        WalletFlowEntity::class,
        WalletSourceEntity::class,
        MemoryRecordEntity::class,
        MemoryEmbeddingEntity::class,
        MemorySourceEntity::class,
        MemoryLinkEntity::class,
        MemoryFtsEntity::class,
        MemorySummaryEntity::class,
        MemoryTaskEntity::class,
        MemoryAccessGrantEntity::class,
        MemoryRecallReceiptEntity::class,
        MemoryWatermarkEntity::class,
        MemoryVersionEntity::class,
        PresetProfileEntity::class,
        PresetItemEntity::class,
        WorldbookMountEntity::class,
        PromptSnapshotEntity::class,
        CharacterEntity::class,
        NpcBindingEntity::class,
        PersonaEntity::class,
        RelationEntity::class,
        RelationPositionEntity::class,
        WorldbookEntity::class,
        WorldbookEntryEntity::class,
    ],
    version = DB_VERSION,
    exportSchema = true,
)
abstract class IslandDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun conversationDao(): ConversationDao
    abstract fun stickerDao(): StickerDao
    abstract fun walletDao(): WalletDao
    abstract fun memoryDao(): MemoryDao
    abstract fun memoryAuxDao(): MemoryAuxDao
    abstract fun presetDao(): PresetDao
    abstract fun characterDao(): CharacterDao
    abstract fun personaDao(): PersonaDao
    abstract fun relationDao(): RelationDao
    abstract fun worldbookDao(): WorldbookDao
    abstract fun worldbookShelfDao(): WorldbookShelfDao

    companion object {
        fun build(context: Context): IslandDatabase =
            Room.databaseBuilder(context.applicationContext, IslandDatabase::class.java, DB_NAME)
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                    MIGRATION_18_19,
                    MIGRATION_19_20,
                    MIGRATION_20_21,
                    MIGRATION_21_22,
                    MIGRATION_22_23,
                    MIGRATION_23_24,
                    MIGRATION_24_25,
                    MIGRATION_25_26,
                    MIGRATION_26_27,
                )
                .build()
    }
}
