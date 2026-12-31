# Simeji Clean

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | [Português (Brasil)](README.pt-BR.md) | **Bahasa Indonesia** | [Türkçe](README.tr.md) | [Español](README.es.md)

Simeji Clean adalah modul Xposed yang menyembunyikan pop-up kampanye otomatis (seperti kuis konversi) saat papan ketik dibuka, serta menyembunyikan panel iklan yang ditampilkan Simeji di pencarian Google Play Store.

Tombol normal, tema, saran konversi, serta panel emoji, stiker, dan kaomoji yang dibuka secara manual tetap berfungsi seperti biasa.

Android 12 atau lebih baru (`minSdk 31`) · Target Android 16 (`targetSdk 36`) · `arm64-v8a`

## Fitur

- Gunakan sakelar **Sembunyikan promosi** untuk menyalakan atau mematikan penyaringan. Pengaturan disimpan oleh Vector dan diterapkan otomatis ke Simeji meski Simeji Clean ditutup.
- **Jeda pembelajaran untuk input pribadi dan pengguna lain** — Aktif secara default dan terpisah dari filter iklan. Di kolom yang meminta agar input tidak dipelajari dan di profil selain pengguna 0, termasuk Folder Aman dan profil kerja, Simeji menghentikan pembelajaran, pencatatan riwayat, dan konversi cloud. Konversi di perangkat tetap tersedia.
- Kartu status menampilkan ikon dan pesan untuk menunjukkan modul siap, iklan diblokir, hook belum terkonfirmasi, versi Simeji tidak didukung, atau perlindungan crash sedang aktif.
- Tombol **Muat ulang Simeji** hanya memulai ulang Simeji. Jika Simeji sedang aktif, Simeji kembali dipilih setelah mulai ulang; jika papan ketik lain sedang dipakai, pilihan tidak berubah.
- Semua layar memakai skema warna Material 3 yang mengikuti mode terang/gelap sistem. Pada perangkat yang mendukung, aktifkan **Material You** di aplikasi untuk warna dinamis sesuai wallpaper; jika dimatikan atau tidak didukung, tema biru standar digunakan.
- Layar penuh **Lisensi sumber terbuka** (`LicensesActivity`) menghimpun teks lengkap MIT License aplikasi beserta pustaka yang dibundel dan dirujuk, lengkap dengan pencarian berdasarkan nama, lisensi, atau ID serta fitur salin teks dan atribusi.

## Bahasa yang didukung

UI aplikasi dan README mendukung **10 bahasa**:

- Jepang, Inggris, Korea, Tionghoa Sederhana, Tionghoa Tradisional, Rusia, Portugis (Brasil), Indonesia, Turki, dan Spanyol

Secara default aplikasi mengikuti bahasa sistem. Pada Android 13 atau lebih baru, tersedia dukungan pengaturan **Bahasa aplikasi** OS (`localeConfig`), dan Anda dapat membuka pengaturan bahasa langsung dari aplikasi.

## Persyaratan

- Perangkat Arm 64-bit (`arm64-v8a`) dengan Android 12 atau lebih baru (`minSdk 31`; target Android 16 / `targetSdk 36`).
- Framework seperti Vector yang mendukung modern libxposed API 102. Legacy API 82 tidak didukung.
- Simeji (`com.adamrocker.android.input.simeji`). Analisis perangkat dilakukan pada versi 23.7 (`versionCode 968`); [catatan pengujian perangkat awal](testing.md) mencakup 23.6.1 (`versionCode 966`).

Memasang APK saja pada perangkat standar tanpa root tidak cukup. Akses root (`su`) yang diminta saat mulai hanya digunakan untuk tombol muat ulang; pengaturan dan hook tetap berfungsi jika Anda menolaknya.

## Pemasangan

1. Pasang APK rilis bertanda tangan dari [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) atau [GitHub Releases](https://github.com/OneUI-Mods/simeji-clean/releases), lalu **buka Simeji Clean sekali**.
2. Aktifkan Simeji Clean di Vector dan pilih **hanya Simeji** sebagai cakupannya. Tidak perlu menambahkan Play Store, SystemUI, Sistem Android, atau aplikasi tujuan input lainnya.
3. Muat ulang Simeji dan buka pencarian Play Store. Tidak perlu mulai ulang perangkat atau soft reboot.
4. Periksa kartu status di Simeji Clean dan pastikan panel iklan putih tidak lagi muncul di atas papan ketik.

Setelah pemasangan atau pembaruan, buka Simeji Clean untuk meminta status terbaru dari modul yang berjalan di Simeji. Anda dapat memeriksa status tanpa membuka papan ketik.

## Migrasi dari v0.2.0

Mulai v0.2.1, ID aplikasi kembali menjadi `net.ryuya_dev.simejiclean` seperti seri v0.1.x. Versi baru terpasang terpisah dari v0.2.0 sehingga Anda perlu mengaturnya kembali:

1. Nonaktifkan v0.2.0 (`dev.ryuya.simejiclean`) di Vector.
2. Pasang dan buka APK baru, lalu aktifkan versi baru di Vector dengan hanya Simeji di cakupannya.
3. Muat ulang Simeji. Setelah memastikan versi baru bekerja, hapus pemasangan versi lama.

## Menonaktifkan dan pemulihan

Matikan kedua sakelar untuk menghentikan kedua fitur. Atau, nonaktifkan modul di Vector lalu muat ulang Simeji. Modul ini tidak mengubah partisi sistem, APK Simeji, maupun pengaturan iklan yang ada.

Perlindungan crash (`StartupGuard`) memeriksa proses sebelumnya, waktu, alasan keluar, dan tingkat kepentingan untuk mendeteksi crash Java atau native saat inisialisasi atau pengoperasian hook. Tiga crash berurutan dalam waktu singkat akan menjeda hook pada peluncuran berikutnya. Paksa berhenti biasa dan kegagalan penemuan yang tertangani pada versi tak didukung tidak dihitung. Perlindungan ini tidak dapat menjamin pencegahan seluruh boot loop sistem.

Memperbarui Simeji Clean atau Simeji otomatis mengatur ulang perlindungan crash. Untuk melanjutkan secara manual, ketuk **Atur ulang perlindungan crash** di aplikasi lalu muat ulang Simeji.

## Kompatibilitas, batasan, dan privasi

- **Analisis dinamis** — `PopupDiscovery` memakai dexlib2 (`org.smali:dexlib2:2.5.2`) untuk menemukan target hook di APK Simeji dari referensi tata letak, tipe, pola kode, dan relasi pemanggilan. Hasil cache dipakai ulang untuk APK yang sama dan dianalisis ulang setelah pembaruan.
- **Kompatibilitas** — Perlindungan dimulai setelah pengaturan dimuat dan hook terpasang. Jika pembaruan Simeji mengubah target opsional seperti riwayat simbol atau konversi cloud, fungsi tersebut mungkin tetap berjalan seperti biasa.
- **Saat mulai** — penyimpanan terenkripsi perangkat (DE) menjaga pengaturan dan status `ConfigStorage`, cache `PopupDiscovery`, serta status `StartupGuard` tetap tersedia sebelum pembukaan kunci pertama setelah mulai ulang (Direct Boot).
- **Cakupan proses** — hook hanya berjalan di proses papan ketik (IME) utama Simeji dan segera melepas diri dari proses pembantu non-IME maupun paket lain.
- **Privasi** — Modul mengenali Play Store melalui nama paket dan input pribadi melalui flag IME serta informasi pengguna. Teks atau saran tidak direkam. Modul melewati permintaan konversi cloud yang didukung tanpa menyaring seluruh lalu lintas atau meminta izin jaringan.

## Pengembangan dan lisensi

**0.2.19** (`versionCode 27`) — Memperbaiki masalah yang membuat status hook tetap belum terkonfirmasi hingga papan ketik dibuka.

APK rilis hanya menargetkan ABI `arm64-v8a` dan memakai R8 untuk mengecilkan kode serta sumber daya. Build menggunakan `localeFilters` untuk mempertahankan 10 bahasa yang didukung saja (`en`, `ja`, `ko`, `b+zh+Hans`, `b+zh+Hant`, `ru`, `pt-rBR`, `in`, `tr`, `es`) dan mengecualikan metadata tak perlu, guna mengurangi ukuran APK dan pemakaian memori DEX di proses Simeji.

Simeji Clean dirilis di bawah [MIT License](../LICENSE). Kunci penandatanganan dan APK pihak ketiga tidak disertakan dalam repositori.

[Pengembangan dan analisis](development.md) · [Lingkungan build](build-environment.md) · [Pengemasan rilis bertanda tangan](releasing.md)

## Dukung pengembangan

Jika proyek ini bermanfaat bagi Anda, Anda bisa mendukung pengembangannya melalui [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Dukung pengembangan](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
