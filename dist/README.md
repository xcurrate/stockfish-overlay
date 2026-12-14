# APK siap install

`StockfishOverlay-arm64-debug.apk` sudah berisi engine Stockfish 11 (arm64) dan
siap dipasang di HP Android 8.0+ (arm64-v8a).

- Versi: 1.1 (versionCode 2)
- Ukuran: ~2.0 MB
- SHA-256: `2c5efef472649b209f86b7b5b17b3db5f479e1bdb687eea16aea505c8c840a02`
- Ditandatangani dengan debug key (untuk pemakaian pribadi/sideload, bukan Play Store).

## Cara install

1. Salin APK ke HP (USB, Google Drive, dll), lalu buka file-nya dan izinkan
   "Install unknown apps" untuk aplikasi file manager/browser yang dipakai.
2. Atau lewat adb:
   ```bash
   adb install -r StockfishOverlay-arm64-debug.apk
   ```
3. Buka **Stockfish Overlay** → **Buka pengaturan izin** → aktifkan
   *Tampil di atas aplikasi lain*.
4. Tekan **Tampilkan jendela melayang**.

## Catatan

- Hanya untuk perangkat **arm64-v8a** (hampir semua HP modern).
- Fitur **Scan papan di layar** meminta izin capture layar (MediaProjection) setiap
  kali dipakai. Setelah capture, pilih 4 sudut papan dan susun bidak di editor.
- APK ini berisi Stockfish (GPLv3). Source dan resep build ada di
  `third_party/stockfish/`.
- Untuk membangun ulang APK: `./gradlew :app:assembleDebug`.
