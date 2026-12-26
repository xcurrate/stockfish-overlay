# Stockfish Overlay (Android)

GUI catur **jendela melayang** (floating overlay) untuk engine Stockfish. Papan catur
tampil di atas aplikasi lain, bisa digeser, dan langsung dianalisa oleh engine di
perangkat. Cocok untuk menganalisa posisi sambil membuka aplikasi/website catur.

Berbeda dari DroidFish yang berupa aplikasi penuh, aplikasi ini fokus pada satu hal:
**papan + analisa engine yang melayang di atas aplikasi lain**.

## Fitur

- Jendela melayang di atas aplikasi lain (butuh izin *Tampil di atas aplikasi lain*).
- Papan catur interaktif: ketuk bidak lalu ketuk tujuan. Hanya langkah legal
  (dihitung oleh library `chesslib`) yang diterima. Promosi otomatis menjadi ratu.
- Analisa Stockfish real-time: skor (dalam pion / mat), depth, jumlah node, dan
  baris principal variation (PV).
- **Panah langkah terbaik** digambar langsung di papan setelah engine selesai
  menghitung.
- Tempel **FEN** dari clipboard (mis. dari chess.com/lichess) lalu analisa posisi itu.
- **Scan papan dari layar**: tangkap layar aplikasi catur lain, pilih 4 sudut papan,
  lalu kenali bidak otomatis dengan model TFLite 13 kelas (kosong + 6 bidak putih +
  6 bidak hitam). Kotak yang meragukan ditandai oranye dan bisa dikoreksi di editor
  8x8 sebelum FEN dikirim ke overlay.
- **Scan cepat**: setelah kalibrasi 4 sudut sekali, cukup ketuk **Scan cepat**
  setiap kali lawan melangkah. Aplikasi memakai sesi MediaProjection yang sama,
  menangkap layar, memotong papan dengan sudut tersimpan, dan mengenali posisi
  tanpa memilih sudut lagi. Jika hasilnya kurang yakin, editor koreksi terbuka
  otomatis dengan posisi yang sudah terisi.
- Model mengenali papan dengan **sisi putih di bawah**. Jika aplikasi catur
  menampilkan hitam di bawah, gunakan editor untuk mengoreksi posisi.
- Salin FEN posisi saat ini, balik papan, reset ke posisi awal, toggle papan
  lewat ikon lingkaran, terapkan langkah terbaik Stockfish langsung ke papan,
  dan tutup.
- **Mode analisa** memakai tombol terpisah **Putih**, **Hitam**, dan
  **Keduanya** di overlay maupun layar utama.
- **Undo/redo**: batalkan atau ulangi langkah, hasil scan, tempel FEN, dan reset.
  Tombol ↶/↷ tersedia di overlay dan di editor koreksi; riwayat disimpan per sesi.
  Tombol Analisa dan Terapkan berada di atas Undo/Redo.
- Pengaturan depth, jumlah thread, dan ukuran hash tabel.
- Analisa otomatis setiap posisi berubah (bisa dimatikan).

## Yang dibutuhkan

- Android Studio (JDK 17+) atau Gradle 8.7 + Android SDK 34.
- Perangkat Android 8.0+ (minSdk 26), **arm64-v8a** (hampir semua HP modern).
- **Engine sudah dibundel**: Stockfish 11 arm64 ada di
  `app/src/main/jniLibs/arm64-v8a/libstockfish.so` (lihat `third_party/stockfish/`).
  Build langsung jalan tanpa langkah tambahan.

## APK siap install

`dist/StockfishOverlay-arm64-debug.apk` sudah berisi engine dan bisa langsung
dipasang (sideload). Lihat `dist/README.md`.

## Mengganti / memperbarui engine (opsional)

Bagian ini hanya perlu jika Anda ingin memakai binary Stockfish lain (mis. versi
yang lebih baru). Android 10+ melarang mengeksekusi file yang bisa ditulis aplikasi (aturan W^X).
Karena itu engine harus ikut dipaketkan di dalam APK sebagai "native library", lalu
dijalankan dari folder native library yang read-only.

Cara pakainya:

1. Siapkan binary Stockfish **aarch64/arm64 Android**. Pilih salah satu:
   - Ambil `libstockfish.so` dari APK aplikasi Stockfish/DroidFish yang sudah Anda
     punya:
     ```bash
     unzip -o droidfish.apk 'lib/arm64-v8a/*' -d extracted
     ```
   - Build sendiri dengan Android NDK. Resep yang dipakai project ini ada di
     `third_party/stockfish/` (Stockfish 11, GPLv3), atau lihat
     <https://github.com/cabinroomstudio/stockfish-android-build>. Hasil build
     dinamai `libstockfish.so`.
2. Salin ke project dengan nama **`libstockfish.so`**:
   ```bash
   tools/install-stockfish.sh /path/ke/libstockfish.so arm64-v8a
   # atau langsung:
   cp /path/ke/libstockfish.so app/src/main/jniLibs/arm64-v8a/libstockfish.so
   ```
3. Build ulang aplikasi. Saat dijalankan, layar utama akan menampilkan
   `Engine : ADA` beserta path-nya.

Catatan:
- Nama file **harus** diawali `lib` dan berakhiran `.so` (mis. `libstockfish.so`),
  supaya Android mengekstraknya ke `nativeLibraryDir` dengan izin eksekusi.
- `app/build.gradle` sudah mengatur `packaging { jniLibs { useLegacyPackaging = true;
  keepDebugSymbols += "**/libstockfish.so" } }` agar binary tidak dirusak proses strip.
- Untuk HP 32-bit (jarang), letakkan binary 32-bit di `app/src/main/jniLibs/armeabi-v7a/`.

## Build

```bash
# dari root project
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Atau buka folder project di Android Studio lalu **Run**.

## Cara pakai

1. Buka aplikasi, tekan **Buka pengaturan izin** lalu aktifkan
   *Tampil di atas aplikasi lain* (Allow display over other apps).
2. (Android 13+) izinkan notifikasi agar notifikasi service melayang tampil.
3. Tekan **Tampilkan jendela melayang**.
4. Geser jendela lewat bagian judul. Ketuk bidak lalu ketuk kotak tujuan untuk
   mengubah posisi; engine otomatis menganalisa (jika analisa otomatis aktif).
5. Untuk posisi dari aplikasi lain: salin FEN di sana, lalu tekan **Tempel FEN**.
6. Kalibrasi pertama: buka posisi di aplikasi catur, lalu tekan **Scan papan** di
   overlay. Izinkan capture layar (jika dialog meminta memilih aplikasi, pilih
   aplikasi catur yang papannya ingin dipindai), geser 4 titik ke sudut papan,
   tekan **Lanjut**. Editor akan terisi otomatis; koreksi kotak bergaris oranye
   jika perlu, lalu tekan **Analisa FEN**.
7. Setelah kalibrasi, setiap lawan selesai melangkah cukup tekan **Scan cepat**.
   Overlay menangkap layar, memotong papan dengan sudut tersimpan, mengenali
   posisi, lalu langsung menganalisa. Jika hasilnya meragukan, editor koreksi
   terbuka otomatis.
8. **Analisa** menjalankan pencarian; **Stop** menghentikannya.

## Struktur project

```
app/src/main/java/com/openhands/stockfishoverlay/
├── MainActivity.kt            # izin overlay, pengaturan, start/stop service
├── FloatingWindowService.kt   # foreground service + WindowManager + UI overlay
├── Prefs.kt                   # penyimpanan pengaturan
├── engine/UciEngine.kt        # proses engine + protokol UCI (stdin/stdout)
├── engine/EngineInfo.kt       # parser baris "info ... pv ..."
├── scan/ScreenCapturePermissionActivity.kt  # izin MediaProjection
├── scan/ScreenCapture.kt                    # tangkap satu frame layar
├── scan/ScreenCaptureSession.kt             # sesi capture untuk Scan cepat
├── scan/BoardWarp.kt                        # warp 4 sudut ke papan persegi
├── scan/BoardCropActivity.kt                # pilih 4 sudut + warp perspektif
├── scan/PositionEditorActivity.kt           # editor posisi + auto-recognition
├── scan/PieceRecognizer.kt                   # inferensi TFLite 13 kelas
├── scan/FenBuilder.kt                       # susun/validasi FEN
├── ui/ChessBoardView.kt       # papan catur, interaksi langkah legal, panah best move
├── ui/CropOverlayView.kt      # 4 titik sudut papan
└── ui/BoardSetupView.kt       # grid 8x8 editor posisi
app/src/main/jniLibs/arm64-v8a/libstockfish.so   # engine Stockfish 11 (dibundel)
app/src/main/assets/chess_pieces.tflite          # model pengenal bidak
app/src/test/java/.../FenBuilderTest.kt          # unit test FEN (JUnit)
tools/train_piece_classifier.py                  # latih model dari set bidak Lichess/chess.com
third_party/stockfish/       # source + resep build + lisensi GPLv3 engine
dist/                        # APK siap install
```

## Lisensi

- Kode aplikasi ini: bebas Anda gunakan/modifikasi.
- `chesslib` (com.github.bhlangonijr:chesslib): Apache License 2.0.
- **Stockfish: GPLv3.** APK ini berisi binary Stockfish. Corresponding Source
  (source resmi Stockfish 11 + resep build) ada di `third_party/stockfish/`.
  Jika Anda mendistribusikan APK, patuhi GPLv3. Untuk pemakaian pribadi aman.

## Troubleshooting

- **`Engine : TIDAK ADA`** — binary belum ada di `jniLibs/<abi>/libstockfish.so`
  atau ABI tidak cocok. Cek `Build.SUPPORTED_ABIS` di layar utama.
- **Jendela tidak muncul** — izin overlay belum aktif. Buka pengaturan izin.
- **Scan gagal / hasil hitam** — pastikan aplikasi catur terlihat saat menekan Scan,
  izin capture layar diberikan, dan overlay tidak menutupi papan. Coba ulangi.
- **FEN dari scan ditolak** — pastikan tepat satu raja putih dan satu raja hitam,
  pion tidak di baris 1/8, dan hak castling sesuai posisi raja/rook.
- **Engine langsung mati** — binary bukan untuk Android/arm64, atau bukan ELF yang
  valid. Coba jalankan `file libstockfish.so` (harus `ELF 64-bit ... ARM aarch64`).
- **Analisa lambat** — naikkan thread, atau turunkan depth.
