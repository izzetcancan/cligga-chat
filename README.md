# CliggaChat

CliggaChat is a decentralized, peer-to-peer (P2P) Android messaging
application designed to enable secure, real-time communication between
nearby devices without requiring an internet connection or a centralized
server.

The application utilizes Bluetooth Classic and Wi-Fi Direct for device
discovery, connection establishment, and message transmission. It
implements application-layer encryption to provide message confidentiality
and integrity.

## Features

- **Serverless Architecture:** Direct device-to-device communication
  without relying on centralized servers or external infrastructure.
- **Offline Communication:** Messaging without internet access or
  cellular connectivity.
- **Dual Communication Protocols:** Support for Bluetooth Classic
  and Wi-Fi Direct.
- **End-to-End Encryption:** Secure message transmission using
  ECDH, HKDF-SHA256, and AES-256-GCM.
- **Device Verification:** Trust on First Use (TOFU) based
  device fingerprint verification.
- **Local Data Persistence:** Conversation history stored locally
  using Room with application-layer encryption.
- **Message Delivery Tracking:** Acknowledgment-based message
  delivery and status tracking.
- **Performance Monitoring:** Measurement of encryption overhead,
  decryption overhead, message latency, and peer discovery duration.

## Technology Stack

| Component | Technology |
|---|---|
| Platform | Android |
| Programming Language | Kotlin |
| User Interface | Jetpack Compose |
| Architecture | Clean Architecture, MVVM |
| Dependency Injection | Dagger Hilt |
| Database | Room |
| Concurrency | Kotlin Coroutines, Flow |
| Networking | Bluetooth RFCOMM, Wi-Fi Direct |
| Key Exchange | ECDH (P-256) |
| Key Derivation | HKDF-SHA256 |
| Message Encryption | AES-256-GCM |
| Build System | Gradle Kotlin DSL |

## System Requirements

- Android 8.0 (API 26) or higher
- Bluetooth Classic support
- Wi-Fi Direct support
- Required Bluetooth, Wi-Fi, and nearby device permissions
