# APK siap install

`StockfishOverlay-arm64-debug.apk` sudah berisi engine Stockfish 11 (arm64) dan
siap dipasang di HP Android 8.0+ (arm64-v8a).

- Versi: 1.7 (versionCode 10)
- Ukuran: ~3.7 MB
- SHA-256: `b129735d8c3fb0f34afbe022feac5d343298f8d56f09404221c52e7a0ac8783e`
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
- Fitur **Scan papan di layar** memakai MediaProjection. Izin capture diminta sekali
  per sesi; setelah kalibrasi 4 sudut, **Scan cepat** memakai sesi yang sama.
  Bidak dikenali otomatis dengan model TFLite; kotak ragu ditandai oranye di editor.
- Model mengenali papan dengan **putih di bawah**. Untuk papan hitam di bawah,
  koreksi di editor.
- **Undo/redo** tersedia di overlay dan editor koreksi; riwayat ikut membatalkan
  hasil scan, tempel FEN, dan reset. Analisa lama diabaikan setelah undo/redo
  supaya eval, prediksi, dan panah tidak tertinggal di posisi yang salah.
- **Prediksi 3 langkah** tampil dalam notasi SAN di bawah PV; prediksi mengikuti
  principal variation Stockfish dan diperbarui selama analisa berjalan.
  Tiga panah prediksi memakai warna berbeda: hijau untuk langkah 1, oranye untuk
  langkah 2, dan biru untuk langkah 3. Tombol **ON/OFF** di samping baris prediksi
  mematikan/menghidupkan prediksi; saat OFF hanya panah langkah terbaik yang tampil.
- Tombol **Tutup** dipindahkan ke baris status di bagian bawah, jauh dari
  tombol minimize di kanan atas, supaya tidak salah tekan.
- APK ini berisi Stockfish (GPLv3). Source dan resep build ada di
  `third_party/stockfish/`.
- Untuk membangun ulang APK: `./gradlew :app:assembleDebug`.
