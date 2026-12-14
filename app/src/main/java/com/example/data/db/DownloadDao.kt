package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.DownloadTaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download_tasks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_tasks WHERE id = :id")
    suspend fun getById(id: Long): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks")
    suspend fun getAllSnapshot(): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE status IN ('QUEUED', 'SCHEDULED') ORDER BY createdAt ASC")
    suspend fun getQueuedTasks(): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE status IN ('DOWNLOADING', 'ANALYZING', 'MERGING')")
    suspend fun getActiveTasks(): List<DownloadTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: DownloadTaskEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<DownloadTaskEntity>): List<Long>

    @Update
    suspend fun update(task: DownloadTaskEntity)

    @Query(
        """
        UPDATE download_tasks
        SET status = :status,
            speedBytesPerSec = :speedBytesPerSec,
            etaSeconds = :etaSeconds,
            errorMessage = :errorMessage
        WHERE id = :id
        """
    )
    suspend fun updateStatus(
        id: Long,
        status: String,
        speedBytesPerSec: Long = 0L,
        etaSeconds: Long = -1L,
        errorMessage: String? = null
    )

    @Query(
        """
        UPDATE download_tasks
        SET downloadedBytes = :downloadedBytes,
            totalBytes = :totalBytes,
            speedBytesPerSec = :speedBytesPerSec,
            etaSeconds = :etaSeconds,
            segmentsJson = :segmentsJson,
            hlsTotalSegments = :hlsTotalSegments,
            hlsDoneSegments = :hlsDoneSegments
        WHERE id = :id
        """
    )
    suspend fun updateProgress(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        etaSeconds: Long,
        segmentsJson: String,
        hlsTotalSegments: Int,
        hlsDoneSegments: Int
    )

    @Query("UPDATE download_tasks SET sha256 = :sha256 WHERE id = :id")
    suspend fun updateSha256(id: Long, sha256: String)

    @Query("UPDATE download_tasks SET url = :newUrl, status = 'PAUSED', errorMessage = NULL WHERE id = :id")
    suspend fun updateUrl(id: Long, newUrl: String)

    @Query("UPDATE download_tasks SET speedLimitKbps = :limitKbps WHERE id = :id")
    suspend fun updateTaskSpeedLimit(id: Long, limitKbps: Long)

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM download_tasks WHERE status = 'COMPLETED'")
    suspend fun clearCompleted()
}
