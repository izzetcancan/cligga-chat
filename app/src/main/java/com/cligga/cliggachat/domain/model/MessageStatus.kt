package com.cligga.cliggachat.domain.model

/**
 * Represents the delivery status of a message.
 */
enum class MessageStatus {
    /** Message created but not yet sent to socket */
    SENDING,
    
    /** Message successfully sent to socket */
    SENT,
    
    /** ACK received from peer confirming delivery */
    DELIVERED,
    
    /** Read receipt received from peer (optional) */
    READ,
    
    /** Message failed to send (network error, encryption error) */
    FAILED
}
