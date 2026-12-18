package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.data.api.MessageDto
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {

    @Query(
        """
        SELECT * FROM messages
        ORDER BY CASE WHEN serverId IS NULL THEN 1 ELSE 0 END DESC,
                 timeSeconds DESC,
                 COALESCE(serverId, 0) DESC,
                 sortOrder DESC
        """
    )
    fun observeAllDescending(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE localKey = :localKey LIMIT 1")
    suspend fun getByLocalKey(localKey: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE serverId = :serverId LIMIT 1")
    suspend fun getByServerId(serverId: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE clientId = :clientId LIMIT 1")
    suspend fun getByClientId(clientId: String): MessageEntity?

    @Query("SELECT MAX(serverId) FROM messages WHERE serverId IS NOT NULL")
    suspend fun getMaxServerId(): Long?

    @Query("SELECT MIN(serverId) FROM messages WHERE serverId IS NOT NULL")
    suspend fun getMinServerId(): Long?

    @Query("SELECT * FROM messages WHERE status IN ('sending', 'failed') ORDER BY sortOrder ASC")
    suspend fun getUnsentMessages(): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MessageEntity)

    @Query("UPDATE messages SET status = :status WHERE localKey = :localKey")
    suspend fun updateStatusByLocalKey(localKey: String, status: String)

    @Query("UPDATE messages SET status = :status WHERE serverId = :serverId")
    suspend fun updateStatusByServerId(serverId: Long, status: String)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()

    @Transaction
    suspend fun upsertServerMessages(dtos: List<MessageDto>) {
        for (dto in dtos) {
            val existingByClient = dto.client_id?.takeIf { it.isNotBlank() }?.let { getByClientId(it) }
            val existing = existingByClient ?: getByServerId(dto.id)

            val localKey = existing?.localKey
                ?: dto.client_id?.takeIf { it.isNotBlank() }
                ?: "srv_${dto.id}"

            val resolvedStatus = dto.status ?: existing?.status ?: MessageStatus.SENT

            upsert(
                MessageEntity(
                    localKey = localKey,
                    serverId = dto.id,
                    fromRole = dto.from,
                    text = dto.text,
                    imageUrl = dto.image?.url ?: existing?.imageUrl,
                    imageWidth = dto.image?.w ?: existing?.imageWidth,
                    imageHeight = dto.image?.h ?: existing?.imageHeight,
                    localImagePath = existing?.localImagePath,
                    clientId = dto.client_id ?: existing?.clientId,
                    timeSeconds = dto.time,
                    sortOrder = existing?.sortOrder ?: (dto.time * 1000L + (dto.id % 1000L)),
                    status = resolvedStatus
                )
            )
        }
    }

    @Transaction
    suspend fun markLocalMessageSent(localKey: String, dto: MessageDto) {
        val existing = getByLocalKey(localKey)
        val resolvedStatus = dto.status ?: MessageStatus.SENT
        upsert(
            MessageEntity(
                localKey = localKey,
                serverId = dto.id,
                fromRole = dto.from,
                text = dto.text ?: existing?.text,
                imageUrl = dto.image?.url ?: existing?.imageUrl,
                imageWidth = dto.image?.w ?: existing?.imageWidth,
                imageHeight = dto.image?.h ?: existing?.imageHeight,
                localImagePath = existing?.localImagePath,
                clientId = dto.client_id ?: existing?.clientId,
                timeSeconds = dto.time,
                sortOrder = existing?.sortOrder ?: (dto.time * 1000L),
                status = resolvedStatus
            )
        )
    }
}
