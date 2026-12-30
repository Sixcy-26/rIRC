# rIRC - Randooom IRC

[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-0B1F3A?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack%20Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-132E54?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![minSdk](https://img.shields.io/badge/minSdk-24-D62828)](./app/build.gradle.kts)
[![Version](https://img.shields.io/badge/version-1.0.4-B91C1C)](./CHANGELOG.md)
[![Distribusi](https://img.shields.io/badge/Distribusi-GitHub%20Releases-B91C1C?logo=github&logoColor=white)](https://github.com/Sixcy-26/rIRC/releases)

> Open-source Android IRC-style chat app built with Kotlin + Jetpack Compose (Material 3), powered by Nostr.

> Obrolan gaya IRC yang terasa akrab, tampil modern, dan dibuat mandiri untuk Android.

```text
+------------------------------------------------------------------+
|  rIRC  ::  Randooom IRC                                 [ # ]    |
|  ------------------------------------------------------(( ))     |
|  Status      #indonesia      #bantuan      DM         ((  ))     |
|  navy:#0B1F3A  white:#FFFFFF  red:#D62828  bg:#F4F7FB  (( ))    |
|  > pesan tampil sederhana. identitas tetap milik kamu.           |
+------------------------------------------------------------------+
```

**rIRC** (`com.sixcy.randooomirc`) adalah **aplikasi chat Android open-source bergaya IRC** (terpisah dari Randooom 2.0) berbasis **Nostr**. Fokusnya: bahasa Indonesia yang mudah dipahami, room/channel yang rapi, perintah IRC sederhana, dan kontrol data lokal yang jelas.

**Keywords:** Android IRC chat app, Kotlin, Jetpack Compose, Nostr, messaging app, open-source, chat channel, DM.

## Kenapa rIRC?

- **Mirip IRC, tapi lebih ramah:** Status, Kanal, dan DM dengan perintah sederhana.
- **Tampilan tegas:** palet navy-putih-merah, gaya monospace, tanpa warna dinamis.
- **Data lokal lebih jelas:** avatar/media/cadangan/riwayat disimpan per akun (UID) di perangkat.
- **Distribusi mandiri:** rilis lewat GitHub Releases (bukan rilis resmi Google Play Store atau App Store).

## Fitur Utama

### 1) Ruang obrolan terisolasi
- **Status**: info/status aplikasi (bukan feed chat publik).
- **Kanal**: ruang publik seperti `#indonesia`, `#bantuan`, atau kanal baru lewat `/createchannel` / `/join`.
- **DM**: pesan pribadi lewat `/msg`.
- Identitas room DM diprioritaskan stabil:
  - `dm:pk:<64-char hex>` (prioritas, saat identitas publik tersedia)
  - `dm:nick:<normalized>` (fallback)
- Setiap room punya riwayat, draft, dan unread sendiri (tidak tercampur).
- Tab channel/DM non-default bisa ditutup; ada rekomendasi room populer saat join.

### 2) Perintah & profil
Perintah yang tersedia:
- `/help` - bantuan perintah lengkap.
- `/join <#channel>` - masuk/buka tab kanal.
- `/createchannel <nama> [topik]` - buat/buka kanal.
- `/msg <nick> <pesan>` - kirim DM.
- `/me <aksi>` - aksi gaya IRC.
- `/whois <nick|pubkey>` - lihat profil pengguna.
- `/profile` - buka/edit profil kamu.
- `/setting` - buka pengaturan.

Profil mendukung nama/avatar lokal. Avatar diproses lokal (crop 1:1 / resize) dan disimpan per akun. Daftar user/profil menampilkan avatar (Coil) atau inisial berwarna.

### 3) Chat modern ala IRC
- **Emote bergerak** (emoji Unicode + emotikon IRC klasik) dengan mode jumbo untuk pesan emote-only.
- **Picker emote cepat** dan autocomplete `/command` serta mention `@nick` dari user aktif room.
- **Aksi pesan (long-press)**: balas (reply, NIP-10), reaksi cepat (NIP-25 kind 7), salin teks, sembunyikan untuk saya, hapus pesan sendiri (NIP-09 kind 5), dan coba kirim lagi.
- **Status kirim pesan**: pending / terkirim (relay OK) / gagal.
- **Warna nick otomatis** berbasis hash agar percakapan ramai mudah diikuti.
- Indikator online/offline (heuristik aktivitas terlihat).

### 4) DM, relay, dan media
- **DM terenkripsi via relay (NIP-04, kind 4)** saat pubkey peer diketahui (subscribe + decrypt lokal), dengan fallback lokal bila pubkey belum diketahui.
- **Pengaturan relay manual** di Settings: tambah/hapus/reset/tes koneksi relay Nostr (disimpan lokal).
- **Upload gambar nyata** (Blossom, auth Nostr kind 24242; fallback nostr.build) lalu kirim URL https agar bisa tampil di perangkat user lain; preview lokal tetap dipakai.
- Media lokal juga didukung (`rirc://media/...`) dengan viewer zoom/pan.
- Server obrolan ditampilkan dengan alias ramah seperti `rirc://srv/<alias>` di UI.

### 5) Notifikasi & koneksi
- Notifikasi chat masuk memakai channel Android terpisah:
  - `rirc_chat_msg` (pesan masuk)
  - `rirc_cuy_alert` (alert CUY)
- Pola getar CUY: `[0, 120, 90, 120, 180, 260, 110, 140]` ms.
- Ada supresi saat room aktif sedang dibuka.
- Preferensi notifikasi/getar/ritme disimpan per-UID.
- **Layanan foreground** menjaga koneksi tetap aktif saat aplikasi keluar (mode "Selalu Online").
- Koneksi relay dituning agar lebih cepat (timeout/backoff/polling) dan ada antrian publish yang di-flush saat socket terbuka.

### 6) Pengaturan, privasi, dan penyimpanan lokal
- Pengaturan tampilan: ukuran font monospace dan toggle animasi emote.
- Kelola daftar pengguna diblokir (unblock) dari Settings.
- Ekspor riwayat room aktif ke TXT/JSON (`exports/`) dan bersihkan riwayat per room.
- Penyimpanan lokal per akun (`RircLocalChatStore` + `RircAuthStore`): riwayat channel/DM/status, tab terbuka/aktif, draft, profil, mapping nick->pubkey, reaksi, status kirim, reply ref, daftar hapus/sembunyikan/blokir, preferensi UI/notifikasi/relay.
- State disimpan otomatis saat `onStop()` (`flushPersistence`).

### 7) Pembaruan aplikasi (GitHub Releases)
- Saat aplikasi dibuka, rIRC mengecek rilis terbaru dari GitHub Releases.
- Jika ada versi baru, pengguna akan melihat layar pembaruan (wajib sebelum lanjut).
- Alur pembaruan: **Cek Rilis** -> **Unduh APK** -> **Pasang Pembaruan**.
- Pemasangan memakai `FileProvider` + `ACTION_VIEW` installer Android; jika izin "sumber tidak dikenal" belum aktif, aplikasi akan membuka pengaturan izin untuk paket ini.
- Sumber pembaruan hanya GitHub Releases repo ini (bukan Play Store/App Store).

### 8) Keamanan & pertahanan lokal
- **Isolasi data per-UID** (contoh area penyimpanan lokal):
  - `avatars/<uid>/`
  - `chat_media/<uid>/`
  - `nostr_vault/<uid-aman>/`
- Cadangan akun lokal terenkripsi memakai format `RIRC_BK1:` / berkas `.rirc` (untuk pemulihan akun di perangkat).
- Filter anti-spam lokal untuk membatasi flood/hashtag/URL massal.

## Perintah Slash

| Perintah | Fungsi |
|---|---|
| `/help` | Menampilkan bantuan perintah |
| `/join <#channel>` | Masuk/buka tab kanal |
| `/createchannel <nama> [topik]` | Membuat/membuka kanal |
| `/msg <nick> <pesan>` | Mengirim DM |
| `/me <aksi>` | Aksi gaya IRC |
| `/whois <nick\|pubkey>` | Melihat profil pengguna |
| `/profile` | Buka/edit profil |
| `/setting` | Buka pengaturan |

## Privasi & Data

- rIRC tidak memakai Firebase dan tidak memakai analytics/tracker iklan.
- Data profil/avatar/media/riwayat/preferensi disimpan lokal di perangkat (per akun).
- DM dapat dikirim terenkripsi lewat relay (NIP-04) saat identitas pubkey peer tersedia.
- Cek pembaruan mengakses endpoint GitHub Releases.
- Backup akun lokal bersifat sensitif; simpan dengan aman.

Dokumen privasi: [`PRIVACY.md`](./PRIVACY.md)

## Build & Jalankan

Prasyarat:
- Android Studio / Android SDK
- JDK 21 (proyek ini memakai JBR dari Android Studio)

```powershell
# Debug
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "C:\Program Files\Android\Android Studio\jbr\bin;" + $env:Path
.\gradlew.bat :app:assembleDebug

# Release (unsigned)
.\gradlew.bat :app:assembleRelease -x lintVitalRelease
```

> Catatan: signing release produksi belum dikonfigurasi di repo; APK rilis debug-key bisa ditandatangani lokal dengan `apksigner`.

## Catatan Rilis

- Versi saat ini: **1.0.4** (`versionCode 5`)
- Changelog: [`CHANGELOG.md`](./CHANGELOG.md)
- Distribusi: [GitHub Releases](https://github.com/Sixcy-26/rIRC/releases)

---
Made with Kotlin + Jetpack Compose.
