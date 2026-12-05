# R6DECK — launcher untuk Retroid Pocket 6

Launcher Android bergaya Steam Deck untuk Retroid Pocket 6 (Android 13). Game dari folder ROM,
aplikasi Android, dan semua emulator ada di satu halaman depan. Game baru otomatis muncul setiap
launcher dibuka lagi atau saat **Sync** (tombol **Y**).

## Cara pasang

### 1. Unduh APK
Buka halaman **[Releases](https://github.com/romanoor18/R6DECK/releases/latest)**. Karena repo ini
private, login dulu ke GitHub. Di bagian **Assets**, unduh dua file:

| File | Wajib? | Fungsinya |
|---|---|---|
| `R6DECK.apk` | Ya | Launcher-nya |
| `R6DECK-PerfHelper.apk` | Disarankan | Mengganti mode performa, lampu stik, dan gaya kontroler langsung |

Bisa langsung diunduh lewat browser di Retroid, atau diunduh di PC lalu disalin ke Retroid lewat
kabel USB.

### 2. Install
1. Buka `R6DECK.apk` dari notifikasi unduhan atau dari aplikasi **Files**.
2. Kalau Android bilang aplikasi ini tidak boleh menginstall dari sumber tidak dikenal, ketuk
   **Settings**, nyalakan **Allow from this source**, lalu kembali dan ketuk **Install**.
3. Kalau muncul peringatan **Play Protect**, ketuk **More details → Install anyway**.
4. Ulangi untuk `R6DECK-PerfHelper.apk`. Perf Helper memang tidak punya ikon di daftar aplikasi;
   ia bekerja di belakang layar.

### 3. Setup pertama kali
Buka **R6DECK**. Setup-nya ada 4 langkah:

1. **Welcome**: ketuk **Get started**.
2. **Allow access**:
   - **Files → Allow**: nyalakan *Allow access to manage all files*. Ini supaya R6DECK bisa membaca
     folder ROM dan game baru muncul sendiri.
   - **R6DECK Power → Turn on**: di halaman Accessibility, pilih **R6DECK Power** lalu nyalakan.
     Dipakai untuk Sleep, Restart, Power off, Clean (menutup semua aplikasi), dan gaya kontroler.
   - **Default Home → Choose**: pilih **R6DECK** supaya tombol Home selalu membuka R6DECK.
   - **Perf Helper** otomatis bertanda **Done** kalau `R6DECK-PerfHelper.apk` sudah terpasang.

   Lalu ketuk **Continue**.
3. **Artwork from SteamGridDB**: tempel API key gratis dari steamgriddb.com (tombol **Get a free
   key** membuka halamannya), lalu **Save & continue**. Boleh **Skip** dan diisi nanti di Settings.
4. **Ready**: ketuk **Start playing**.

Setup bisa diulang kapan saja lewat **Settings → Run setup again**.

### 4. Tambah game
- **Otomatis**: folder di `Roms/` (memori internal atau SD card) dengan nama yang dikenali, misalnya
  `PSP`, `PS2`, `GBA`, `SNES`, `FC`, langsung dibuatkan sistemnya (lihat [Folder ROM](#folder-rom)).
  Tekan **Y** untuk Sync.
- **Manual**: tekan **START** untuk Settings, lalu di **Systems / Consoles** pilih:
  - **Add System**: pilih konsol, folder ROM, dan emulator.
  - **Detect Roms folders**: cari ulang folder `Roms/`.
  - **Scan whole device**: cari game di seluruh memori.
- Pastikan emulatornya sudah terpasang. Untuk RetroArch, core-nya juga harus sudah diunduh di
  RetroArch.

### Tombol
| Tombol | Fungsi |
|---|---|
| D-pad / stik | Pindah pilihan |
| A | Buka / main |
| B | Kembali |
| X | Favorit (game) · Edit (aplikasi) |
| Y | Sync |
| L1 / R1 | Ganti kategori |
| SELECT | Menu samping |
| START | Settings |

### Update ke versi baru
Unduh `R6DECK.apk` yang baru dari Releases, lalu install seperti biasa di atas versi lama.
Pengaturan, artwork, dan game tetap tersimpan.

### Kembali ke launcher bawaan
Buka **Android Settings → Apps → Default apps → Home app**, lalu pilih launcher bawaan Retroid.
Setelah itu R6DECK dan Perf Helper bisa di-uninstall seperti aplikasi biasa.

### Kalau ada masalah
| Masalah | Solusi |
|---|---|
| **R6DECK Power** tidak bisa dinyalakan ("Restricted setting") | Buka **Android Settings → Apps → R6DECK**, ketuk menu **⋮** di kanan atas → **Allow restricted settings**, lalu coba nyalakan lagi. |
| "App not installed" saat update | APK-nya ditandatangani kunci lain (misalnya APK dari tab Actions). Pakai APK dari Releases, atau uninstall versi lama dulu (pengaturan ikut hilang). |
| Game tidak muncul | Pastikan akses **Files** sudah diizinkan, nama foldernya dikenali, lalu tekan **Y** untuk Sync. |
| Mode performa / lampu stik tidak berubah | Install `R6DECK-PerfHelper.apk` dari Releases yang sama dengan R6DECK-nya. |
| Emulator gagal membuka game | Di **Settings → Systems / Consoles → Edit**, nyalakan **Send as content://**, atau ganti emulatornya. |
| Tidak ada gambar cover | Isi SteamGridDB API key di Settings, lalu Sync. |

## Fitur
- **Halaman depan bergaya hero**: background besar dari artwork game, daftar game, dan rail kategori
  di kanan (ganti dengan **L1 / R1**).
- **Artwork dari SteamGridDB** dan editor artwork: ganti cover, hero, dan logo per game atau aplikasi,
  dari SteamGridDB atau galeri.
- **Mode performa** Standard / Performance / High lewat *R6DECK Perf Helper*, dengan animasi intro
  R6DECK dalam warna mode.
- **Downloads**: ikut unduhan Play Store (progres, kecepatan, sisa waktu).
- **Menu samping**: bersihkan RAM (menutup aplikasi di latar belakang), power, pengaturan.
- **Lampu stik**: warna sendiri (kiri dan kanan bisa beda), warna mode, warna layar, atau status.
- **Paket suara menu** dari DeckThemes (seperti Audio Loader di Steam Deck).
- **Baterai berbentuk cincin**: warnanya ikut sisa baterai, dan saat dicas terisi animasi air
  dengan ikon petir.
- **Setup pertama kali**: SteamGridDB key (bisa dilewati), izin akses, dan sambutan.

## Isi repo
| Folder | Isi |
|---|---|
| `app/` | Launcher R6DECK (`com.retrohome.launcher`) |
| `perfhelper/` | R6DECK Perf Helper: mengganti mode performa. Harus ditandatangani dengan kunci yang sama dengan launcher. |
| `.github/workflows/` | Build APK otomatis di GitHub Actions |

## Cara build
- **Android Studio**: buka folder ini (File → Open), tunggu Gradle sync, lalu Build → Build APK(s).
- **Command line** (JDK 17 + Android SDK 35 + Gradle 8.9): `gradle assembleRelease`
- **GitHub Actions**: setiap push otomatis di-build. APK ada di tab **Actions** → pilih run →
  **Artifacts**.

> APK dari GitHub Actions ditandatangani kunci debug milik GitHub, beda dengan APK yang dibuat di PC.
> Uninstall dulu versi lama sebelum memasangnya, dan pasang launcher + Perf Helper dari build yang sama.

## SteamGridDB
API key dibuat di https://www.steamgriddb.com/profile/preferences/api, lalu ditempel di setup
pertama kali atau di **Settings**. Key hanya tersimpan di perangkat, tidak pernah di kode.

## Folder ROM
Folder di `Roms/` (memori internal atau SD card) yang namanya dikenali, misalnya `PSP`, `FC`, `NES`,
`GBA`, `SNES`, `PSX`, `PS2`, `GC`, `3DS`, `NDS`, `N64`, `MEGADRIVE`, `DREAMCAST`, `CPS2`, atau `FBNEO`,
otomatis dibuatkan sistem dengan emulator yang terpasang. Gambar lokal (`Imgs/`, `covers/`,
`fanart/`, `logos/` di folder ROM) diprioritaskan.

## Hak cipta — repo ini harus tetap private
Suara di `app/src/main/res/raw/` bukan milik proyek ini:
- `boot_chime.wav`: suara boot Steam Deck (Valve)
- `sfx_*.wav`: suara menu PS5 (Sony)

Keduanya hanya untuk pemakaian pribadi. Kalau repo ini mau dibuat public, ganti dulu semua suara itu
dengan suara milik sendiri. Font Plus Jakarta Sans memakai SIL Open Font License.
