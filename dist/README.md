# APK siap install

`StockfishOverlay-arm64-debug.apk` sudah berisi engine Stockfish 11 (arm64) dan
siap dipasang di HP Android 8.0+ (arm64-v8a).

- Versi: 2.6 (versionCode 19)
- Ukuran: ~3.7 MB
- SHA-256: `0fad71f24c20539831c2947b21d921d3774c6f7ae73261591ea2388ac40dd48d`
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
5. Di layar utama, tekan **Izinkan tahan di latar belakang** dan setujui. Pada
   Xiaomi/Oppo/Vivo, aktifkan juga **Autostart** dan kunci aplikasi di daftar
   recent supaya overlay tidak dimatikan oleh sistem.

## Catatan

- Hanya untuk perangkat **arm64-v8a** (hampir semua HP modern).
- **Scan papan**: ambil screenshot, atur 4 sudut papan, lalu koreksi posisi di
  editor. Paling fleksibel, tetapi lebih lambat.
- **Scan cepat**: memakai 4 sudut yang sudah dikalibrasi dan sesi capture yang
  sama, lalu langsung mengenali dan menerapkan posisi. Kalau keyakinan rendah,
  editor koreksi dibuka. Tombol **Putih/Hitam** di samping *Scan cepat* memilih
  giliran yang disimpan ke FEN; pilihan ini juga diteruskan ke editor.
- **Tata letak jendela terakhir** (posisi papan, posisi ikon, status tampil, dan
  orientasi papan) disimpan dan dipulihkan saat overlay ditampilkan lagi.
- **Ikon lingkaran sebagai toggle**: ikon bulat 56 dp dengan simbol kuda selalu
  terlihat selama overlay aktif. Ketuk untuk menyembunyikan papan, ketuk lagi
  untuk menampilkannya di posisi terakhir. Geser ikon untuk memindahkannya;
  posisi ikon tidak mengubah posisi papan.
- Titik kecil di sudut ikon menunjukkan status analisa: **abu-abu** = belum
  analisa, **kuning** = sedang analisa, **hijau** = selesai, **merah** = error.
- **Mode analisa** memakai tiga tombol terpisah: **Putih**, **Hitam**, dan
  **Keduanya**. Tombol yang aktif ditandai hijau. Pilihan ini ada di overlay dan
  layar utama. Jika memilih satu pihak, Stockfish hanya menganalisa saat giliran
  pihak itu; giliran lawan dilewati dan status menampilkan "menunggu giliran".
  Mode ini juga berlaku untuk tombol Analisa manual.
- **Opacity jendela** diatur lewat slider 30–100% di layar utama dan langsung
  berlaku saat jendela terbuka. Ikon lingkaran tetap 100% agar mudah terlihat.
- **Terapkan langkah terbaik**: setelah analisa menghasilkan langkah, tombol
  **Terapkan e2e4** (atau langkah yang sedang dianalisa) aktif di bawah tombol
  Analisa. Ketuk tombol itu untuk menjalankan langkah Stockfish langsung di
  papan tanpa menggeser bidak. Promosi ikut terbaca dari notasi UCI, misalnya
  `e7e8q`. Tombol nonaktif saat posisi berubah atau belum ada hasil analisa.
  Tombol **Analisa** dan **Terapkan** berada di atas tombol **Undo/Redo**.
- **Posisi terpisah**: ikon lingkaran bisa digeser sendiri tanpa menggeser
  papan. Papan selalu kembali ke posisi terakhir saat ditampilkan lagi.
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
- Overlay berjalan sebagai foreground service dengan notifikasi, memakai
  `START_STICKY`, dan tetap hidup saat task dihapus. Tombol izin baterai membantu
  sistem tidak membunuhnya; tidak ada aplikasi yang bisa 100% kebal dari RAM
  killer atau pengaturan pabrikan.
- APK ini berisi Stockfish (GPLv3). Source dan resep build ada di
  `third_party/stockfish/`.
- Untuk membangun ulang APK: `./gradlew :app:assembleDebug`.
