package com.cligga.cliggachat.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val content: String,
    val peerAddress: String,
    val isFromMe: Boolean,
    val timestamp: Long,
    val status: String = "SENDING"
)

