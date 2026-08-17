# Brain.md — Local Hotspot Share Android App

## 1. Project Vision

Build an Android app that allows two or more phones connected to the same Wi‑Fi/mobile hotspot to discover each other and securely exchange text, links, images, videos, documents, ZIP files, and other user-selected files over the local network.

The primary goal is **fast, private, offline-capable local sharing without requiring cloud storage or an Internet connection**.

Example:

```text
Phone 1 ───── Same Hotspot / Local Wi‑Fi ───── Phone 2
   │                                             │
   ├── Text / Links ────────────────────────────►│
   ├── Images ──────────────────────────────────►│
   ├── Videos ──────────────────────────────────►│
   ├── PDF / ZIP / Documents ───────────────────►│
   └── Other Files ─────────────────────────────►│
```

---

## 2. Core Requirements

### 2.1 Device Discovery

The app must discover compatible devices on the same local network.

Preferred discovery strategy:

1. Android NSD / mDNS as the primary mechanism.
2. UDP discovery as a fallback where appropriate.
3. Manual IP connection as a fallback/debug option.
4. QR-based pairing can be added later.

The app must not assume that Internet access exists.

### 2.2 Device Identity

Each installation should have a locally generated persistent device ID.

Example:

```text
deviceId = UUID
deviceName = "Sam's Phone"
```

Do not use sensitive hardware identifiers such as IMEI as the application identity.

### 2.3 Pairing

Discovery alone must not grant access to private data.

Recommended flow:

```text
Device discovered
       ↓
Connection request
       ↓
User approval
       ↓
Pairing/authentication
       ↓
Secure session established
       ↓
Data transfer allowed
```

The UI should clearly show which device is requesting access.

---

## 3. Supported Content

### Text

- Plain text
- Multi-line text
- Clipboard-pasted text

### Links

- HTTP/HTTPS links
- Other recognized URI schemes when supported
- Display URL before opening

### Images

Examples:

- JPG
- JPEG
- PNG
- WEBP
- GIF where supported

### Videos

Examples:

- MP4
- MKV
- WEBM
- Other Android-supported formats

### Documents

Examples:

- PDF
- TXT
- DOC/DOCX
- XLS/XLSX
- PPT/PPTX

### Archives

Examples:

- ZIP
- Other user-selected archive formats

### Generic Files

The system should support arbitrary user-selected files through Android's Storage Access Framework.

Do not hard-code a small extension whitelist as the only mechanism.

---

## 4. Transfer Architecture

Use different mechanisms for different data types.

### Small realtime data

Use WebSocket or another persistent local connection for:

- Text
- Links
- Device events
- Transfer metadata
- Progress events
- Pairing/session messages

### Large files

Use HTTP/TCP-based streaming or another reliable local transport.

Example:

```text
Sender
  │
  ├── Transfer metadata
  │
  ├── File size
  ├── MIME type
  ├── File name
  ├── Hash
  │
  └── Streaming file data
          │
          ▼
       Receiver
```

Never load an entire large video/ZIP into RAM.

Use streaming I/O.

---

## 5. Recommended Protocol

Create an application-level protocol.

Example message types:

```text
HELLO
DEVICE_INFO
PAIR_REQUEST
PAIR_ACCEPT
PAIR_REJECT
SESSION_INIT
TEXT
LINK
TRANSFER_OFFER
TRANSFER_ACCEPT
TRANSFER_REJECT
TRANSFER_START
TRANSFER_PROGRESS
TRANSFER_PAUSE
TRANSFER_RESUME
TRANSFER_CANCEL
TRANSFER_COMPLETE
TRANSFER_FAILED
PING
PONG
DISCONNECT
```

Example transfer metadata:

```json
{
  "transferId": "uuid",
  "name": "video.mp4",
  "size": 104857600,
  "mimeType": "video/mp4",
  "sha256": "...",
  "modifiedTime": 1234567890
}
```

The actual file bytes must not be placed inside JSON.

---

## 6. Large File Transfer

### Requirements

- Streaming
- Progress reporting
- Cancellation
- Pause/resume where feasible
- Integrity verification
- Error recovery
- Duplicate transfer detection
- Background transfer support where Android permits it

### Chunking

Large files should be transferred in chunks rather than as one giant memory buffer.

Example:

```text
File
 │
 ├── Chunk 0
 ├── Chunk 1
 ├── Chunk 2
 ├── ...
 └── Chunk N
```

The chunk size should be configurable and tested against different Android devices/network conditions.

### Resume

Maintain:

```text
transferId
fileId/hash
currentOffset
totalSize
```

If a transfer stops:

```text
100 MB total
60 MB received
     ↓
Resume from approximately 60 MB
```

Always verify the final file hash before marking the transfer complete.

---

## 7. Integrity

For every important file transfer:

1. Sender calculates SHA-256.
2. Sender sends metadata.
3. Receiver accepts transfer.
4. Receiver streams file to temporary storage.
5. Receiver calculates SHA-256.
6. Compare hashes.
7. If equal → mark complete.
8. If different → mark failed/corrupted.

Never treat a completed socket transfer as proof that the file is valid.

---

## 8. Security Model

### Threat Model

Assume another unknown device may also be connected to the same hotspot.

Therefore:

- Discovery must not equal authorization.
- Incoming connections must be authenticated.
- Transfers must be authorized.
- Sensitive metadata should not be unnecessarily exposed.

### Transport Security

Prefer an authenticated encrypted session.

Possible design:

```text
Discovery
   ↓
Pairing
   ↓
Key agreement
   ↓
Authenticated encrypted session
   ↓
Transfer
```

Use established Android/Java/Kotlin cryptographic APIs or well-reviewed cryptographic libraries.

Do not invent a custom encryption algorithm.

### Pairing Options

Possible UX:

- Numeric verification code
- QR code
- Explicit accept/reject
- Previously paired trusted devices

---

## 9. Android Storage

Use Android's modern storage APIs.

For user-selected files:

- Storage Access Framework
- `ACTION_OPEN_DOCUMENT`
- `ACTION_OPEN_DOCUMENT_MULTIPLE`
- Content URIs

Avoid requiring broad filesystem access when it is unnecessary.

For received files:

- Save to an app-managed temporary location first.
- Verify integrity.
- Then move/copy to the user-selected destination or appropriate shared storage location.

Do not silently overwrite existing files.

---

## 10. Clipboard Handling

The app may provide a manual:

```text
Paste → Send
```

workflow.

Optional clipboard monitoring should follow Android platform restrictions and privacy expectations.

Never continuously upload clipboard contents without an explicit user action.

---

## 11. UI Architecture

Recommended screens:

### Home

```text
Local Share

Status:
🟢 Local network available

Devices:
• Phone 2
• Tablet
```

### Device Connection

```text
Phone 2 wants to connect.

[ Accept ] [ Reject ]
```

### Send

```text
Text
[.........................]

[ Send ]

[ Select Files ]

Recent transfers
```

### Transfer

```text
video.mp4

45% ━━━━━━━━━░░░░░

32 MB / 70 MB

[ Pause ] [ Cancel ]
```

### Receive

```text
Incoming file

video.mp4
70 MB

[ Accept ] [ Reject ]
```

---

## 12. Architecture

Recommended Android architecture:

```text
UI
 │
 ▼
ViewModel
 │
 ▼
Use Cases
 │
 ▼
Repository
 │
 ├───────────────┐
 ▼               ▼
Discovery      Transfer
Service        Service
 │               │
 ▼               ▼
Local Network / Secure Session
 │
 ▼
Storage
```

Suggested components:

```text
app/
├── ui/
├── domain/
├── data/
│   ├── discovery/
│   ├── pairing/
│   ├── protocol/
│   ├── transfer/
│   └── storage/
├── service/
├── security/
└── native/
```

---

## 13. Kotlin vs C++

Do not move the entire networking stack to C++ only for the purpose of making reverse engineering harder.

Recommended approach:

### Kotlin/Java

Use for:

- Android UI
- Lifecycle
- Services
- Permissions
- Storage Access Framework
- Notifications
- NSD integration
- Web/HTTP APIs where appropriate
- Application state

### C++

Use only when there is a concrete technical reason, such as:

- CPU-heavy processing
- Specialized native library
- Media processing
- Performance-critical native operation

JNI should have a small, stable interface.

Security must come from proper authentication, authorization, encryption, and backend-independent protocol design—not from hiding networking code in native binaries.

---

## 14. Background Operation

Large transfers may need to continue while the app UI is not visible.

Use Android-appropriate background execution mechanisms.

The implementation must respect:

- Foreground service rules
- Notification requirements
- Battery restrictions
- Android version differences

Do not assume a normal background thread can run indefinitely.

---

## 15. Permissions

Request only permissions that are actually required by the Android version and implementation.

Potentially relevant areas:

- Nearby/local network access
- Notifications
- Foreground service
- User-selected files/media

Permission handling must be version-aware.

The app should remain usable when optional permissions are denied.

---

## 16. Network Edge Cases

Must handle:

- Same hotspot but no Internet
- Phone hotspot client isolation
- Network changes
- Wi-Fi disconnect
- Hotspot turned off
- IP address changes
- Device sleeping
- App process death
- Connection timeout
- Duplicate device discovery
- Multiple simultaneous transfers
- Weak/unstable Wi-Fi
- Receiver running out of storage

Important:

Some hotspots/APs may enable client isolation. In that situation, two connected phones may be unable to communicate directly even though both appear connected to the same hotspot.

The app should show a useful error instead of endlessly retrying.

---

## 17. Transfer Queue

Create a transfer manager.

Example:

```text
TransferManager
 ├── queued
 ├── running
 ├── paused
 ├── completed
 └── failed
```

Each transfer should have:

```text
transferId
direction
deviceId
fileName
mimeType
size
bytesTransferred
state
createdAt
error
```

Allow multiple files to be queued.

Concurrency should be configurable and tested rather than unlimited.

---

## 18. Notifications

For long-running transfers, show Android notifications such as:

```text
Sending video.mp4
67%

Receiving archive.zip
42%
```

Actions where appropriate:

- Pause
- Resume
- Cancel

Do not expose sensitive file contents in notification text unnecessarily.

---

## 19. Logging

Use structured logs during development.

Example:

```text
DISCOVERY
PAIRING
SESSION
TRANSFER
STORAGE
ERROR
```

Never log:

- Encryption keys
- Authentication secrets
- Private file contents
- Tokens
- Sensitive user data

Release builds should minimize diagnostic logging.

---

## 20. Reliability Rules

Never assume:

```text
connection == transfer complete
```

Instead:

```text
connection
   ↓
metadata accepted
   ↓
bytes streamed
   ↓
expected size received
   ↓
hash verified
   ↓
file committed
   ↓
TRANSFER_COMPLETE
```

Temporary files must be cleaned up after:

- successful completion
- cancellation
- unrecoverable failure
- expired transfer session

---

## 21. Multi-language UI

The app should be designed for:

- English
- Hindi
- Gujarati
- Hinglish

Do not hard-code UI strings inside Kotlin/Java code.

Use Android string resources.

Example:

```text
values/strings.xml
values-hi/strings.xml
values-gu/strings.xml
```

For Hinglish, maintain a separate locale/resource strategy rather than automatically translating every English string at runtime.

All user-visible strings should be localizable.

---

## 22. Accessibility

Support:

- Screen readers
- Proper content descriptions
- Large text
- Good contrast
- Touch targets
- Keyboard navigation where applicable
- Clear progress/status messages

Do not rely only on colors to communicate transfer state.

---

## 23. Performance

Target:

- Low memory usage
- Streaming file I/O
- Minimal unnecessary copying
- Efficient buffers
- Connection reuse where appropriate
- No full-file RAM loading
- Smooth UI during large transfers

Large files should not block the main/UI thread.

---

## 24. MVP

First version should implement only the essentials:

### Phase 1

- Same-network device discovery
- Device name
- Pairing approval
- Text transfer
- Link transfer
- Single-file transfer
- Progress
- Cancel
- SHA-256 verification

### Phase 2

- Multiple files
- Images/videos
- Transfer queue
- Resume
- Background transfers
- Notifications
- Transfer history

### Phase 3

- QR pairing
- Trusted devices
- Better encryption/session management
- Multiple simultaneous devices
- Advanced transfer controls
- Better hotspot compatibility handling

---

## 25. Suggested Package Structure

```text
com.example.localshare

├── MainActivity
│
├── ui
│   ├── home
│   ├── device
│   ├── send
│   ├── receive
│   ├── transfer
│   └── history
│
├── domain
│   ├── model
│   ├── repository
│   └── usecase
│
├── data
│   ├── discovery
│   ├── pairing
│   ├── protocol
│   ├── network
│   ├── transfer
│   └── storage
│
├── security
│
├── service
│
└── native
```

---

## 26. Core Interfaces

Keep the domain layer independent from the networking implementation.

Conceptual interfaces:

```kotlin
interface DeviceDiscovery {
    fun start()
    fun stop()
    fun devices()
}

interface PairingManager {
    suspend fun requestPairing(deviceId: String)
    suspend fun accept(deviceId: String)
    suspend fun reject(deviceId: String)
}

interface TransferManager {
    suspend fun sendText(text: String, deviceId: String)
    suspend fun sendLink(url: String, deviceId: String)
    suspend fun sendFile(uri: Uri, deviceId: String)
    fun observeTransfers()
    suspend fun cancel(transferId: String)
}
```

These are architectural examples, not final production APIs.

---

## 27. Testing Strategy

Test on real Android devices.

### Unit Tests

- Protocol serialization
- Transfer state machine
- Hash verification
- Queue management
- Resume offset calculation

### Integration Tests

- Discovery
- Pairing
- Text transfer
- File transfer
- Cancellation
- Resume
- Corrupted transfer

### Device Tests

Test combinations of:

- Android versions
- Different manufacturers
- Wi-Fi router
- Mobile hotspot
- Weak network
- Large files
- Screen locked/unlocked
- App background/foreground

---

## 28. Security Checklist

Before release:

- [ ] Device discovery does not authorize access
- [ ] User approval required for unknown devices
- [ ] Authenticated session established
- [ ] Transport encrypted
- [ ] File integrity verified
- [ ] No secrets hard-coded in the APK
- [ ] No sensitive data in logs
- [ ] Temporary files protected
- [ ] Received files never automatically executed
- [ ] File overwrite behavior is safe
- [ ] Storage permissions minimized
- [ ] Network errors handled safely
- [ ] Authentication/session expiry implemented

---

## 29. Product Principle

The app should feel like:

> "Select something on Phone 1 → choose Phone 2 → it appears/transfers locally."

The user should not need to understand:

- IP addresses
- Ports
- TCP
- WebSocket
- Encryption
- File chunks
- Hashes

All networking complexity should remain behind a simple UI.

---

## 30. Final Development Goal

Build a reliable Android local-sharing application that works primarily over the same hotspot/local Wi-Fi, supports text/link/file sharing, does not require cloud storage, protects transfers with proper authentication and encryption, and remains usable across different Android devices and network conditions.

The implementation should prioritize:

1. Security
2. Reliability
3. Simple UX
4. Offline/local operation
5. Efficient large-file transfer
6. Android compatibility
7. Maintainable architecture
