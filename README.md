# NoorStream — نور ستريم

[![License: MIT](https://img.shields.io/badge/License-MIT-00C2B2.svg)](LICENSE)
[![Platform: Android](https://img.shields.io/badge/Platform-Android%205.0%2B-green.svg)](#)

**NoorStream** is a lightweight, fast, open-source Android IPTV player supporting **Xtream Codes** API and **M3U / M3U8** playlists (remote URL or local file). Built natively with **Kotlin**, **SQLite**, **OkHttp**, and **Media3 ExoPlayer** — with zero bloat, no ads, and no tracking.

**نور ستريم** هو مشغل IPTV خفيف وسريع ومفتوح المصدر لنظام أندرويد يدعم **أكواد إكستريم (Xtream Codes)** وقوائم **M3U / M3U8** (رابط أو ملف محلي). مبني بالكامل بلغة **Kotlin** ومكتبة **Media3 ExoPlayer** بدون إعلانات أو تتبع.

---

## Features / المميزات

- **Xtream Codes & M3U/M3U8** — Add multiple playlists (Xtream API, M3U URL, or local `.m3u`/`.m3u8` file via Storage Access Framework — no storage permission needed).
- **Ultra-Lightweight Streaming Parsers** — Both the M3U parser (`BufferedReader`) and Xtream JSON parser (`JsonReader`) stream line-by-line with minimal RAM usage, handling 20,000+ channels even on budget phones and Android TV boxes.
- **Fast SQLite Storage** — Batch transactional inserts, indexed search, preserved Favorites & Watch History across re-syncs.
- **Media3 ExoPlayer** — Supports HLS (`.m3u8`), MPEG-TS (`.ts`), DASH, MP4, MKV with OkHttp custom User-Agent & Referer headers.
- **Auto Retry & HLS → TS Fallback** — Automatically falls back from `.m3u8` to `.ts` when an Xtream live stream fails.
- **Full Live TV / Movies / Series / Favorites** — Category chips, debounced search, pull-to-refresh, short EPG inside the player, and series season/episode browsing.
- **Player Controls & Gestures** — Swipe for brightness/volume, double-tap ±10s seek, audio & subtitle track selector, aspect ratio toggle, Picture-in-Picture (PiP), screen lock, and resume playback for VOD.
- **Arabic (RTL) & English (LTR)** — Full bilingual UI with in-app language switcher.
- **Android TV Friendly** — Optional Leanback launcher entry, focus highlight borders, and D-pad shortcuts (Up/Down channel zapping, OK toggle controls).

---

## Building / البناء من المصدر

Requirements:
- JDK 17 or 21
- Android SDK 35 (Build Tools `35.0.0`)
- Gradle 8.8+ (or Android Studio Ladybug+)

```bash
# Debug APK
gradle assembleDebug

# Release APK (R8 minified & shrunk)
gradle assembleRelease

# Run unit tests
gradle testDebugUnitTest
```

Output APKs:
- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release-unsigned.apk`

---

## Tech Stack / التقنيات المستخدمة

| Component | Library |
|-----------|---------|
| Language | Kotlin 2.0 |
| Video Engine | AndroidX Media3 ExoPlayer 1.5.1 (HLS, DASH, OkHttp) |
| Networking | OkHttp 4.12 |
| Local Database | Native Android `SQLiteOpenHelper` (WAL + compiled statements) |
| Image Loading | Coil 2.7 (32 MB capped cache, RGB_565) |
| UI | Material 3 + ViewBinding + RecyclerView (`DiffUtil`) |

---

## Disclaimer / إخلاء مسؤولية

NoorStream is strictly a media player application. It does **not** provide, host, or include any IPTV channels, playlists, or copyrighted media content. Users must supply their own legal Xtream Codes credentials or M3U playlists.

تطبيق نور ستريم هو مشغل وسائط فقط ولا يحتوي على أي قنوات أو اشتراكات أو محتوى محمي بحقوق النشر.

## License

MIT License — see [LICENSE](LICENSE).
