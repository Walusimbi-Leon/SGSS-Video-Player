<div align="center">
  <img src="icon.png" width="128" height="128" alt="SGSS Video Player Icon" />
  <h1>SGSS Video Player</h1>
  <p>A stripped-down, lightweight, <strong>100% offline</strong> Android &amp; Chromebook video player powered by the LibVLC playback engine.</p>
</div>

## What Was Stripped Down

Built from the GPL-2.0 open-source Android video player codebase and trimmed down to the leanest possible offline video player:

- **Zero `INTERNET` permission** — completely offline, no ads, no analytics, no tracking
- Removed remote access server/client, Moviepedia online scraper, network streaming browsers (SMB/FTP/SFTP/UPnP), Cast, Android TV UI, donations/billing modules, Room medialibrary, Hilt, DataBinding, Ktor, Retrofit, and unused translations
- Uses **per-ABI release APKs** (`arm64-v8a`, `armeabi-v7a`, and `x86_64`) with R8 shrinking enabled for minimal download size

## Offline Features

- **External Drives Browser (Android &amp; Chromebook)**: New **Drives** tab automatically detects internal storage, SD cards, USB drives, and ChromeOS removable storage, plus an **Add USB / SD Drive** button to grant persistent access to any external drive or folder. Browse subfolders and play videos directly with live plug/unplug detection.
- **Reliable Local &amp; External Playback**: Multi-strategy offline opener (`File Path` → `ParcelFileDescriptor` → `AssetFileDescriptor` → `URI`) with automatic hardware-to-software decoding fallback to play virtually every local format (MP4, MKV, AVI, MOV, FLV, WMV, WEBM, HEVC/H.265, AC3, DTS) via **LibVLC**.
- Local video library with **Videos**, **Folders**, and **Drives** views, thumbnails, live search, and sort (Date, Name, Size, Duration)
- Auto-resume playback position per video
- Touch gestures: vertical swipe for **brightness** (left) and **volume** (right), horizontal swipe to **seek**, double-tap **±10s**
- Audio track selection, embedded subtitle tracks + load external `.srt`/`.ass`/`.ssa`/`.vtt` files
- Playback speed (`0.5x`–`2.0x`), aspect ratio/fit modes, screen rotation lock, control lock, and Picture-in-Picture (PiP)
- Open local videos directly from any file manager or via the built-in file picker

## Downloads

Signed APK builds are published on the [GitHub Releases](https://github.com/English-Hub1/SGSS-Video-Player/releases) page.

- Choose **`arm64-v8a`** for most modern Android phones and ARM Chromebooks.
- Choose **`armeabi-v7a`** for older 32-bit Android devices.
- Choose **`x86_64`** for Intel/AMD Chromebooks.

## Support & Connect

- **Donate to SGSS**: [https://donate-to-sgss.pages.dev/](https://donate-to-sgss.pages.dev/)
- **Amazon Author Page**: [https://www.amazon.com/author/walusimbileon](https://www.amazon.com/author/walusimbileon)
- **GitHub**: [https://www.github.com/Walusimbi-Leon](https://www.github.com/Walusimbi-Leon)
- **LinkedIn**: [https://www.linkedin.com/in/walusimbileon](https://www.linkedin.com/in/walusimbileon)
- **SGSS on LinkedIn**: [https://www.linkedin.com/company/sgss-org](https://www.linkedin.com/company/sgss-org)
- **Join the community on Discord**: [https://discord.gg/sRdgEJmDwp](https://discord.gg/sRdgEJmDwp)
- **Email**: [walusimbileon2@gmail.com](mailto:walusimbileon2@gmail.com)

## License

Licensed under the **GNU General Public License v2.0** (see [COPYING](COPYING)).
Video decoding uses **LibVLC** (`org.videolan.android:libvlc-all`), licensed under **LGPL v2.1**.
