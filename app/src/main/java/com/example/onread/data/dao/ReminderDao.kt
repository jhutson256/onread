package com.example.onread.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.onread.data.entity.ReminderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderDao {

    @Query("SELECT * FROM reminders ORDER BY timestamp DESC")
    fun getAllReminders(): Flow<List<ReminderEntity>>

    @Query("""
        SELECT * FROM reminders
        WHERE status = 'PENDING'
        ORDER BY timestamp DESC
    """)
    fun getPendingReminders(): Flow<List<ReminderEntity>>

    @Query("""
        SELECT * FROM reminders
        WHERE status = 'PENDING'
    """)
    suspend fun getPendingRemindersList(): List<ReminderEntity>

    @Query("""
        SELECT * FROM reminders
        WHERE status != 'PENDING'
        ORDER BY timestamp DESC
    """)
    fun getHistoryReminders(): Flow<List<ReminderEntity>>

    @Query("""
        SELECT * FROM reminders
        WHERE id = :id
    """)
    fun getReminderById(
        id: Long
    ): Flow<ReminderEntity?>

    @Query("""
        SELECT * FROM reminders
        WHERE status = :status
        ORDER BY timestamp DESC
    """)
    fun getRemindersByStatus(
        status: String
    ): Flow<List<ReminderEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReminder(
        reminder: ReminderEntity
    ): Long

    @Query("""
        SELECT * FROM reminders
        WHERE sourceType = :sourceType
          AND sourceMessageId = :sourceMessageId
        LIMIT 1
    """)
    suspend fun getReminderBySource(
        sourceType: String,
        sourceMessageId: String
    ): ReminderEntity?

    @Query("""
        SELECT * FROM reminders
        WHERE timestamp >= :cutoffTime
    """)
    suspend fun getRemindersSince(
        cutoffTime: Long
    ): List<ReminderEntity>

    @Query("""
        SELECT EXISTS(
            SELECT 1
            FROM reminders
            WHERE (
                phoneNumber = :phoneNumber
                OR (
                    LENGTH(:phoneSuffix) >= 10
                    AND phoneNumber LIKE '%' || :phoneSuffix
                )
            )
            AND LOWER(TRIM(messageBody)) =
                LOWER(TRIM(:messageBody))
            AND status = 'PENDING'
            AND timestamp >= :cutoffTime
        )
    """)
    suspend fun hasRecentPendingReminder(
        phoneNumber: String,
        phoneSuffix: String,
        messageBody: String,
        cutoffTime: Long
    ): Boolean

    @Update
    suspend fun updateReminder(
        reminder: ReminderEntity
    )

    @Query("UPDATE reminders SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String)

    @Delete
    suspend fun deleteReminder(
        reminder: ReminderEntity
    )

    @Query("""
        DELETE FROM reminders
        WHERE id = :id
    """)
    suspend fun deleteReminderById(
        id: Long
    )

    @Query("""
        UPDATE reminders
        SET status = 'DISMISSED'
        WHERE phoneNumber = :phoneNumber
          AND status = 'PENDING'
    """)
    suspend fun dismissRemindersForNumber(
        phoneNumber: String
    )

    @Query("""
        SELECT * FROM reminders
        WHERE status = 'PENDING'
          AND (
              phoneNumber = :phoneNumber
              OR (
                  LENGTH(:phoneSuffix) >= 10
                  AND phoneNumber LIKE '%' || :phoneSuffix
              )
          )
    """)
    suspend fun getPendingRemindersForNumber(
        phoneNumber: String,
        phoneSuffix: String
    ): List<ReminderEntity>

    @Query("""
        UPDATE reminders
        SET status = 'DISMISSED'
        WHERE status = 'PENDING'
          AND LENGTH(:phoneSuffix) >= 7
          AND phoneNumber LIKE '%' || :phoneSuffix
    """)
    suspend fun dismissRemindersForPhoneSuffix(phoneSuffix: String)

    @Query("UPDATE reminders SET status = 'DISMISSED' WHERE id IN (:ids) AND status = 'PENDING'")
    suspend fun dismissRemindersByIds(ids: List<Long>)
}
