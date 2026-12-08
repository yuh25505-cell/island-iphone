package com.island.phone.data.db.worldbook

import androidx.room.Dao
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// 整本书的分类
@Dao
interface WorldbookShelfDao {
    @Query("UPDATE worldbooks SET category = :category WHERE id = :id")
    suspend fun setCategory(id: Long, category: String)
}

// 给世界书表加「分类」一列，原有的书都是没分类
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE worldbooks ADD COLUMN category TEXT NOT NULL DEFAULT ''")
    }
}
