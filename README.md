<img width="256" height="256" alt="icon_128x128@2x" src="https://github.com/user-attachments/assets/90133f83-b4f6-41c6-aab9-25d0859d2a47" />

# Bitchat for Android with Monero

Bitchat is a peer-to-peer messenger for Android. It uses Bluetooth LE and Wi-Fi Aware for nearby mesh chat and Nostr relays for internet messaging. This fork adds an on-device Monero wallet and XMR payments in one-to-one chats.

## Monero wallet for Android

- **Wallet:** Create or restore a mainnet, testnet, or stagenet wallet. View its balance and transaction history, share a receiving address, and configure the Monero daemon used for wallet sync.
- **Payments in chat:** Share an address, request an amount, and send XMR from a private conversation. The wallet supports transaction ID announcements and signed transaction delivery. The demo shows the Android and iOS clients exchanging payment messages.
- **Settlement:** Bitchat carries payment messages over the mesh. The wallet uses the configured Monero daemon to sync and broadcast, and payments settle on the Monero blockchain. Check the receiving wallet's transaction history and confirmation count to verify a payment.

### Demo

The demo shows an iOS wallet preparing a transfer, followed by the payment messages in chat and the incoming transaction details on Android.

https://github.com/user-attachments/assets/5e5b996d-6539-4ce7-a10d-853e4d1f6635

[Download the MP4](docs/media/Bitchat_Monero_Demo.mp4) (2:29)

### Install or build

Use the **Releases** section of this fork for signed Android APKs when available, or [build the Monero branch from source](#building). The [release guide](docs/maintainer-release-guide.md) covers APK signing and verification.

## See it in action

<table>
  <tr>
    <th>Offline mesh conversation</th>
    <th>Geohash globe picker</th>
  </tr>
  <tr>
    <td><img src="docs/screenshots/readme-mesh-chat.png" alt="Active four-peer Bitchat mesh conversation with an image, voice messages, and text messages" width="360"/></td>
    <td><img src="docs/screenshots/readme-geohash-globe.png" alt="Bitchat geohash location picker showing the whole Earth and geohash grid" width="360"/></td>
  </tr>
</table>

## License

This project is released into the public domain. See the [LICENSE](LICENSE.md) file for details.

## Features

- **Dual Transport Architecture**: Bluetooth LE mesh for offline messaging, Nostr relays for internet-based messaging
- **Location-Based Channels**: Geographic chat rooms using geohash coordinates over Nostr relays
- **Intelligent Message Routing**: Automatically chooses the best transport, with queuing and retry when a peer is unreachable
- **End-to-End Encryption**: [Noise Protocol](https://noiseprotocol.org) (XX pattern, X25519 + ChaCha20-Poly1305) for private messages over the mesh
- **Decentralized Mesh Network**: Automatic peer discovery and multi-hop relay over Bluetooth LE (max 7 hops)
- **Wi-Fi Aware Transport**: Higher-bandwidth local mesh on supported devices
- **Channel Chats**: Topic-based group messaging with optional password protection (Argon2id + AES-256-GCM)
- **IRC-Style Commands**: Familiar `/join`, `/msg`, `/who` style interface
- **Tor Support**: Built-in Tor (Arti) for private internet connectivity
- **Emergency Wipe**: Triple-tap to instantly clear all data
- **Cross-Platform**: Binary protocol compatible with bitchat on iOS and macOS

## Technical Architecture

### Bluetooth Mesh Network (Offline)

- Direct peer-to-peer within Bluetooth range, multi-hop relay through nearby devices
- Noise Protocol sessions with forward secrecy; peer identities derived from static keys
- Compact binary packet format with fragmentation, TTL routing, and deduplication
- Adaptive duty cycling and connection limits for battery efficiency
- Foreground service keeps the mesh alive within Android background execution limits

### Nostr Protocol (Internet)

- Global reach via public relays, geohash-based location channels
- Private messages fall back to Nostr for mutual favorites when the mesh is unavailable
- Ephemeral keys per geohash area

### Android Stack

- Kotlin, Jetpack Compose (Material 3), MVVM
- Coroutines and Flow for all networking and state
- Core components: `MeshForegroundService` (persistent connectivity), `BluetoothMeshService` / `WifiAwareMeshService` (transports), `UnifiedMeshService` (transport selection), `NoiseSessionManager` (encryption sessions), `MessageRouter` (mesh/Nostr routing with outbox retry)

## Building

Use JDK 21 and the Android SDK versions listed in [the Gradle version catalog](gradle/libs.versions.toml). The phone app runs on Android 8.0 or later. Build it from a checkout of this fork.

```bash
git switch with-monero
./gradlew :app:assembleDebug
```

Install on a connected device:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The app requests Bluetooth, location (required for BLE scanning), and notification permissions at runtime.

The release workflow builds two independent unsigned copies in a pinned Linux container and compares their bytes before attesting them. See the [Android release guide](docs/maintainer-release-guide.md) for signing and the [reproducible builds guide](docs/reproducible-builds.md) for verification.

## Testing

```bash
# Unit tests
./gradlew test

# Lint
./gradlew lint

# Instrumented tests (requires a device or emulator)
./gradlew connectedAndroidTest
```

Note that BLE mesh behavior is difficult to emulate; protocol and session logic is covered by unit tests, while radio-level behavior needs real devices.
