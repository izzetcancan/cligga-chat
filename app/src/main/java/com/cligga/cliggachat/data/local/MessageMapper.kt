package com.cligga.cliggachat.data.local

import com.cligga.cliggachat.domain.model.Message
import com.cligga.cliggachat.domain.model.MessageStatus

/**
 * Mapper functions to convert between MessageEntity (data layer) and Message (domain layer).
 */

fun MessageEntity.toDomain(): Message = Message(
    id = id,
    content = content,
    peerAddress = peerAddress,
    isFromMe = isFromMe,
    timestamp = timestamp,
    status = try {
        MessageStatus.valueOf(status)
    } catch (e: IllegalArgumentException) {
        MessageStatus.FAILED
    }
)

/**
 * Maps a domain Message back to a MessageEntity for database storage.
 */
@Suppress("unused")
fun Message.toEntity(): MessageEntity {
    return MessageEntity(
        id = id,
        content = content,
        peerAddress = peerAddress,
        isFromMe = isFromMe,
        timestamp = timestamp,
        status = status.name
    )
}

