# TerraSync

**TerraSync** is an offline-first Android GIS, field mapping, and team coordination app powered by **Kotlin**, **Mapsforge VTM**, and a native **Rust** spatial core (`terrasync_core`).

Built to keep maps responsive at 60 FPS with tens of thousands of field markers in zero-signal environments, TerraSync renders vector pin and track tiles directly on-device in Rust.

---

## Features

### Rust Spatial Core & High-Density Mapping
* **On-Device MVT v2 Engine (`rust-core`):** Generates Mapbox Vector Tiles for pins and tracks in sub-millisecond time via JNI (`cargo-ndk`, `arm64-v8a`).
* **Zoom-Scaled Teardrop Pins:** High-contrast status markers (**Done**, **Pending**, **Issue**) with smooth zoom scaling, optional dense-pin clustering, and Arabic/Kurdish label shaping.
* **Offline Maps & Routing:** Offline-only Mapsforge `.map` maps downloaded by region (Kurdistan, Iraq) or country, Organic Maps style, with a built-in world overview when zoomed out, with monthly updates (Day/Night), satellite, contour overlays, distance ruler, multi-stop route optimization, and offline road routing.
* **Android Auto:** Companion car interface for field navigation and nearest-point guidance.

### Streaming Spreadsheet & KML/KMZ Importer
* **Excel (`.xlsx`) & CSV/TSV Support:** Streaming parser handles large sheets on-device without memory spikes.
* **Pre-Import Filtering & Separate Folders:** Filter rows by column values or keyword before importing, and split a grouping column automatically into separate Bookmarks folders.
* **Smart Coordinate Auto-Fix:** Parses combined `lat, lng` / Kobo `_geolocation` cells, corrects swapped coordinates, and converts **UTM Zone 38N** Easting/Northing to WGS84.
* **Templates, Presets & KML Export:** Multi-column Name/Description builder with live Pin #1 preview, Team/Status mapping, duplicate protection, reusable presets, and direct `.kml` export.

### Field Workflow & Sync
* **Local & Cloud Sync:** Work 100% offline or publish live synced folders with a 6-character share code.
* **Lasso & Team Dispatch:** Draw a zone around pins to mark sent, batch-update statuses, or split and dispatch work across field teams.
* **Multilingual & RTL:** English, Kurdish (Badini & Sorani), and Arabic.

---

## Installation

1. Download the latest APK from [**GitHub Releases**](https://github.com/Thamirakkurd/TerraSync-Rust/releases).
2. Install on Android (`arm64-v8a`, Android 8.0+).
3. Grant **Location** permission for GPS tracking and navigation.
4. Download the map of your region from the card on the map (or **Settings -> Offline Maps**); road graphs for offline routing are on the same page.

---

## Quick Start

* **Import Data:** Open **Bookmarks -> `+`** to import `.kml`, `.kmz`, `.xlsx`, or `.csv`.
* **Filter Pins:** Tap the **Filter** button on the map to filter by status, sent state, or assigned team.
* **Lasso Tools:** Enable **Extra Map Tools** in Settings to circle pins on the map for quick batch actions or team dispatch.
* **Share Live Folder:** Tap the folder menu in **Bookmarks** and choose **Upload Cloud** to create a join code.

---

## Architecture

```text
TerraSync-Rust/
├── app/                     # Kotlin Android app (Mapsforge VTM, UI controllers, SQLite WAL, sync)
├── rust-core/               # Native Rust library (pins, spatial index, routing, KML/CSV)
└── .github/workflows/       # Automated CI build (cargo-ndk + signed Gradle release APK)
```

---

## Building from Source

### Prerequisites
* Android SDK (API 34+) & NDK
* Rust toolchain (`aarch64-linux-android` target) + `cargo-ndk`
* JDK 17+

### Commands
```bash
cd rust-core
cargo ndk -t arm64-v8a -o ../app/src/main/jniLibs build --release
cd ..
./gradlew assembleRelease
```

### Release Signing (CI)
Set these GitHub Actions repository secrets for consistent signed release APKs:
`RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.
