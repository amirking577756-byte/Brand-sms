package com.example.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object MessageStatus {
    const val SENDING = "sending"
    const val SENT = "sent"
    const val DELIVERED = "delivered"
    const val READ = "read"
    const val FAILED = "failed"
}

object MessageSender {
    const val USER = "user"
    const val AGENT = "agent"
}

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["serverId"], unique = false),
        Index(value = ["clientId"], unique = false)
    ]
)
data class MessageEntity(
    @PrimaryKey val localKey: String,
    val serverId: Long? = null,
    val fromRole: String,
    val text: String? = null,
    val imageUrl: String? = null,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val localImagePath: String? = null,
    val clientId: String? = null,
    val timeSeconds: Long,
    val sortOrder: Long,
    val status: String
)
