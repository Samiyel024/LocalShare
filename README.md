# LocalShare

<div align="center">
  <h3>Fast, private, offline-capable local file, text, and link sharing between nearby devices.</h3>
</div>

## 📱 About

**LocalShare** is a robust Android application built to enable seamless offline sharing between devices on the same local network or via a mobile hotspot. It leverages a modern, premium **Spatial Design** UI (Dark Grey & Light Blue accents) and provides high-speed file transfers without relying on an active internet connection.

Whether you need to quickly beam a photo to a friend, share a large video file without using cellular data, or send text snippets back and forth securely, LocalShare has you covered.

### 🌟 Key Features

* **Offline File Sharing:** Transfer photos, videos, and documents at Wi-Fi speeds without internet access.
* **Text & Link Beaming:** Instantly share clipboard text, URLs, and snippets.
* **Spatial Design UI:** A premium, glassmorphic UI with smooth rounded corners, floating navigation, and dark spatial gradients.
* **Device Discovery:** Automatically scans and discovers nearby devices running LocalShare on the same subnet.
* **Pairing & Trust:** Securely pair with devices and optionally auto-accept future transfers from trusted devices.
* **Live Transfer Progress:** Real-time progress indicators for both incoming and outgoing transfers.
* **Transfer History:** Easily track, view, and manage your past shared files and texts.

## 📥 Download & Install

You can install the app directly by downloading the pre-built APK included in this repository.

* **[Download LocalShare APK](./APK/LocalShare.apk)** (Click to download or find it in the `APK/` directory)

**Installation Instructions:**
1. Download the `LocalShare.apk` file to your Android device.
2. Open the downloaded file.
3. If prompted, grant your browser or file manager permission to **"Install unknown apps"**.
4. Complete the installation and enjoy fast offline sharing!

## 🛠 Tech Stack

* **Language:** Kotlin
* **UI Framework:** Jetpack Compose (Material 3)
* **Architecture:** MVVM (Model-View-ViewModel)
* **Concurrency:** Kotlin Coroutines & Flow
* **Navigation:** Jetpack Navigation Compose
* **Network & I/O:** `java.net.Socket`, Network Service Discovery (NSD)
* **Local Persistence:** SharedPreferences (for Trusted Devices & Settings)

## 📸 Screenshots

*(Add screenshots of your application here by uploading them to the repository and linking them in this section)*

<div align="center">
  <img src="https://via.placeholder.com/250x500.png?text=Discover+Screen" width="250"/>
  <img src="https://via.placeholder.com/250x500.png?text=Send+Screen" width="250"/>
  <img src="https://via.placeholder.com/250x500.png?text=Settings+Screen" width="250"/>
</div>

## 🚀 Building from Source

If you want to clone this repository and build it yourself using Android Studio:

1. Clone the repository:
   ```bash
   git clone <your_github_repo_url>
   ```
2. Open the project in **Android Studio**.
3. Allow Gradle to sync and download dependencies.
4. Connect your Android device via USB (or use an emulator).
5. Click **Run > Run 'app'** (or use `Shift + F10`) to compile and install the app.

---
*Made with ❤️ using Jetpack Compose.*
