# APK siap install

`StockfishOverlay-arm64-debug.apk` sudah berisi engine Stockfish 11 (arm64) dan
siap dipasang di HP Android 8.0+ (arm64-v8a).

- Ukuran: ~2.0 MB
- SHA-256: `36572fc4e3d91f6e076ae31e6e3732e602ae931bc2f2ea8af8e48b91707c1484`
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
- APK ini berisi Stockfish (GPLv3). Source dan resep build ada di
  `third_party/stockfish/`.
- Untuk membangun ulang APK: `./gradlew :app:assembleDebug`.
