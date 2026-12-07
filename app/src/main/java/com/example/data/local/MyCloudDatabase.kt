package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface CloudFileDao {
    @Query("SELECT * FROM cloud_files ORDER BY dateEpochMillis DESC")
    fun observeAllFiles(): Flow<List<CloudFileEntity>>

    @Query("SELECT * FROM cloud_files ORDER BY dateEpochMillis DESC")
    suspend fun getAllFilesOnce(): List<CloudFileEntity>

    @Query("SELECT * FROM cloud_files WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CloudFileEntity?

    @Query("SELECT * FROM cloud_files WHERE favorite = 1 ORDER BY dateEpochMillis DESC")
    fun observeFavorites(): Flow<List<CloudFileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: CloudFileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(files: List<CloudFileEntity>)

    @Query("UPDATE cloud_files SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE cloud_files SET localPath = :localPath WHERE id = :id")
    suspend fun updateLocalPath(id: String, localPath: String?)

    @Query("UPDATE cloud_files SET lastPlaybackPositionMs = :positionMs, durationMs = :durationMs WHERE id = :id")
    suspend fun updatePlaybackProgress(id: String, positionMs: Long, durationMs: Long)

    @Query("UPDATE cloud_files SET isMissingOnTelegram = :missing WHERE id = :id")
    suspend fun markMissing(id: String, missing: Boolean)

    @Query("DELETE FROM cloud_files WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM cloud_files")
    suspend fun deleteAll()
}

@Dao
interface TransferTaskDao {
    @Query("SELECT * FROM transfer_tasks ORDER BY createdAtMillis DESC")
    fun observeAllTransfers(): Flow<List<TransferTaskEntity>>

    @Query("SELECT * FROM transfer_tasks ORDER BY createdAtMillis DESC")
    suspend fun getAllOnce(): List<TransferTaskEntity>

    @Query("SELECT * FROM transfer_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TransferTaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TransferTaskEntity)

    @Query("DELETE FROM transfer_tasks WHERE status IN ('COMPLETED', 'CANCELLED', 'FAILED')")
    suspend fun clearCompletedHistory()

    @Query("DELETE FROM transfer_tasks WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [CloudFileEntity::class, TransferTaskEntity::class],
    version = 2,
    exportSchema = false
)
abstract class MyCloudDatabase : RoomDatabase() {
    abstract fun cloudFileDao(): CloudFileDao
    abstract fun transferTaskDao(): TransferTaskDao

    companion object {
        @Volatile
        private var INSTANCE: MyCloudDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transfer_tasks ADD COLUMN tdFileId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE transfer_tasks ADD COLUMN remoteFileId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE transfer_tasks ADD COLUMN partialPath TEXT")
                db.execSQL("ALTER TABLE transfer_tasks ADD COLUMN completedPartsJson TEXT")
            }
        }

        fun getInstance(context: Context): MyCloudDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MyCloudDatabase::class.java,
                    "mycloud_index.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
