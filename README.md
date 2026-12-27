<p align="center">
  <img src="docs/banner.png" alt="Ordin" width="100%">
</p>

<p align="center">
  <a href="#download">Download</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#features">Features</a> ·
  <a href="#built-with">Built with</a> ·
  <a href="#build">Build</a>
</p>

<h3 align="center">Find your class, room and exam paper without searching a huge timetable sheet.</h3>

<p align="center">
  <img src="https://img.shields.io/github/actions/workflow/status/lilsameed/Ordin/apk.yml?label=build" alt="Build">
  <img src="https://img.shields.io/github/v/release/lilsameed/Ordin?color=cbc3ae" alt="Release">
  <img src="https://img.shields.io/github/downloads/lilsameed/Ordin/total?color=cbc3ae" alt="Downloads">
  <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84" alt="Android 7.0+">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF" alt="Kotlin">
</p>

## Download

**[Get the latest APK](https://github.com/lilsameed/Ordin/releases/latest)**

1. Download `app-release.apk`.
2. Open it and allow installation if Android asks.
3. Choose your class and you are ready.

## Screenshots

<p align="center">
  <img src="docs/screenshots.png" alt="Ordin screenshots" width="100%">
</p>

## Features

| | |
|---|---|
| **Today view** | Your current and next lecture, with room number |
| **Week and month** | See the whole schedule ahead |
| **Teacher view** | Find any teacher's classes and exam duties |
| **Exam mode** | Date sheet and upcoming papers on the home screen |
| **Reminders** | Notification before each lecture |
| **Widget** | Your schedule on the phone's home screen |
| **Live updates** | Timetable changes published by admins reach the app |
| **In-app updates** | Get new versions from inside the app |
| **Light and dark** | A clean black and white design |

## Built with

- **App:** Kotlin, Jetpack Compose, Room, WorkManager
- **Backend:** Firebase Authentication, Cloud Firestore, Cloud Messaging
- **Admin portal:** HTML, CSS and JavaScript (`admin-web/`)
- **Releases:** GitHub Actions

## Build

You need JDK 21, the Android SDK, your own Firebase project (`app/google-services.json`) and your own signing key.

```bash
git clone https://github.com/lilsameed/Ordin.git
cd Ordin
keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias androiddebugkey -keyalg RSA -validity 10000 -dname "CN=Debug"
./gradlew :app:assembleDebug
```

Release builds run from **Actions → Build APK**.

---

<p align="center">Made by <a href="https://github.com/lilsameed">Sameed</a></p>
