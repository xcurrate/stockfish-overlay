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
- Tempel **FEN** dari clipboard (mis. dari chess.com/lichess) lalu analisa posisi itu.
- Salin FEN posisi saat ini, balik papan, reset ke posisi awal, minimize, dan tutup.
- Pengaturan depth, jumlah thread, dan ukuran hash tabel.
- Analisa otomatis setiap posisi berubah (bisa dimatikan).

## Yang dibutuhkan

- Android Studio (JDK 17+) atau Gradle 8.7 + Android SDK 34.
- Perangkat Android 8.0+ (minSdk 26), **arm64-v8a** (hampir semua HP modern).
- Binary **Stockfish untuk Android** (lihat bagian berikut). Binary Stockfish desktop
  (x86/x86_64 Windows/Linux) **tidak bisa** dipakai di HP.

## Menambahkan engine Stockfish (penting)

Android 10+ melarang mengeksekusi file yang bisa ditulis aplikasi (aturan W^X).
Karena itu engine harus ikut dipaketkan di dalam APK sebagai "native library", lalu
dijalankan dari folder native library yang read-only.

Cara pakainya:

1. Siapkan binary Stockfish **aarch64/arm64 Android**. Pilih salah satu:
   - Ambil `libstockfish.so` dari APK aplikasi Stockfish/DroidFish yang sudah Anda
     punya:
     ```bash
     unzip -o droidfish.apk 'lib/arm64-v8a/*' -d extracted
     ```
   - Build sendiri dengan Android NDK. Contoh resep build yang reproducible:
     <https://github.com/cabinroomstudio/stockfish-android-build> (Stockfish 11,
     GPLv3). Hasil build dinamai `libstockfish.so`.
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
6. **Analisa** menjalankan pencarian; **Stop** menghentikannya.

## Struktur project

```
app/src/main/java/com/openhands/stockfishoverlay/
├── MainActivity.kt            # izin overlay, pengaturan, start/stop service
├── FloatingWindowService.kt   # foreground service + WindowManager + UI overlay
├── Prefs.kt                   # penyimpanan pengaturan
├── engine/UciEngine.kt        # proses engine + protokol UCI (stdin/stdout)
├── engine/EngineInfo.kt       # parser baris "info ... pv ..."
└── ui/ChessBoardView.kt       # papan catur + interaksi langkah legal
app/src/main/jniLibs/<abi>/libstockfish.so   # engine (Anda tambahkan sendiri)
```

## Lisensi

- Kode aplikasi ini: bebas Anda gunakan/modifikasi.
- `chesslib` (com.github.bhlangonijr:chesslib): Apache License 2.0.
- **Stockfish: GPLv3.** Jika Anda mendistribusikan APK yang berisi binary Stockfish,
  keseluruhan distribusi harus mematuhi GPLv3 (sertakan source/penawaran source).
  Untuk pemakaian pribadi tidak ada masalah.

## Troubleshooting

- **`Engine : TIDAK ADA`** — binary belum ada di `jniLibs/<abi>/libstockfish.so`
  atau ABI tidak cocok. Cek `Build.SUPPORTED_ABIS` di layar utama.
- **Jendela tidak muncul** — izin overlay belum aktif. Buka pengaturan izin.
- **Engine langsung mati** — binary bukan untuk Android/arm64, atau bukan ELF yang
  valid. Coba jalankan `file libstockfish.so` (harus `ELF 64-bit ... ARM aarch64`).
- **Analisa lambat** — naikkan thread, atau turunkan depth.
