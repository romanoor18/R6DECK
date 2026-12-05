# R6DECK — launcher untuk Retroid Pocket 6

Launcher Android bergaya Steam Deck untuk Retroid Pocket 6 (Android 13). Game dari folder ROM,
aplikasi Android, dan semua emulator ada di satu halaman depan. Game baru otomatis muncul setiap
launcher dibuka lagi atau saat **Sync** (tombol **Y**).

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

## Pasang di RP6
1. Install `R6DECK.apk` dan `R6DECK-PerfHelper.apk`.
2. Buka R6DECK dan ikuti setup pertama kali.
3. Jadikan R6DECK sebagai Home default.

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
