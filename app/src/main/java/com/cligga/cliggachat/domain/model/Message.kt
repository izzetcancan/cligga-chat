package com.cligga.cliggachat.domain.model

import java.util.UUID

/**
 * Domain model representing a chat message.
 *
 * This is a pure domain model independent of any data source (Room, network, etc.)
 * It represents the business concept of a message in the chat application.
 *
 * @property id Unique identifier for the message (UUID string)
 * @property content The text content of the message
 * @property peerAddress The Bluetooth MAC address or WiFi IP address of the peer device
 * @property isFromMe True if this message was sent by the current user, false if received
 * @property timestamp Unix timestamp (milliseconds) when the message was created
 * @property status Delivery status of the message
 */
data class Message(
    val id: String = UUID.randomUUID().toString(),
    val content: String,
    val peerAddress: String,
    val isFromMe: Boolean,
    val timestamp: Long,
    val status: MessageStatus = MessageStatus.SENDING
)

