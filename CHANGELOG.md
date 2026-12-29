# Changelog

## 1.0.4 (2026-12-29)

### Fitur Baru
- Menambahkan **emote bergerak** (`RircAnimatedEmote`) untuk setiap emoji Unicode (termasuk ZWJ, skin tone, bendera, dan keycap) serta emotikon IRC klasik (`:)`, `:D`, `<3`, `o/`, `\o/`, `;)`, `:P`, `:'(`, `T_T`, dll.) dengan 6 gaya animasi GPU (`BOUNCE`, `HEARTBEAT`, `WAVE`, `SHAKE`, `WOBBLE`, `PULSE`).
- Pesan yang hanya berisi emote (maks. 5 emote) dirender lebih besar (jumbo), sedangkan pesan campuran tetap menganimasikan emote secara inline tanpa mengganggu teks/URL/jam.
- Menambahkan **menu long-press pesan** (`Aksi Pesan`) untuk:
  - **Balas pesan (Reply)** dengan banner preview di atas kolom input, tombol batal, dan tag NIP-10 (`e` + `p`).
  - **Reaksi cepat beranimasi** (NIP-25 `kind 7`) dengan badge reaksi bergerak di bawah pesan yang bisa ditekan langsung.
  - **Salin Teks**, **Sembunyikan untuk saya** (termasuk pesan lokal), **Hapus Pesan** milik sendiri (NIP-09 `kind 5`), dan **Coba Kirim Lagi** untuk pesan yang gagal terkirim.
- Menambahkan **indikator status pengiriman pesan** pada pesan milik sendiri: `...` (`PENDING`), `✓` (`SENT` setelah relay `OK`), dan `!` merah (`FAILED`).
- Menambahkan **warna nick otomatis** berbasis hash (10 warna kontras tinggi ala IRC klasik) agar percakapan ramai lebih mudah diikuti.
- Menambahkan **DM terenkripsi nyata via relay (NIP-04, kind 4)**: `/msg` mengirim event DM terenkripsi ke relay saat pubkey peer diketahui (subscribe DM masuk + decrypt lokal), dengan fallback lokal bila pubkey belum diketahui.
- Menambahkan **pengaturan server relay manual** di Settings: tambah/hapus relay, tes/ulang koneksi, dan reset ke relay default (tersimpan lokal).
- Menambahkan **upload gambar nyata (Blossom, auth Nostr kind 24242; fallback nostr.build)** saat kirim gambar, lalu mem-publish URL https ke chat agar bisa tampil di perangkat user lain (preview lokal tetap dipakai).
- Menambahkan **ekspor riwayat chat room aktif** ke file TXT+JSON (`exports/`) dan opsi **bersihkan riwayat per room**.
- Menambahkan UX chat: picker emote cepat + autocomplete `/command` dan `@nick`, avatar/inisial berwarna di daftar user & popup profil, tutup tab channel/DM non-default, rekomendasi room populer, pengaturan ukuran font & toggle animasi emote, serta kelola daftar blokir.

### Perbaikan
- Memperbaiki nama pengguna yang muncul sebagai `Pengguna-xxxx`:
  - Menghapus batas `since` 2 jam pada permintaan metadata profil (kind 0) dan perintah `/whois` agar profil lama tetap terbaca dari relay.
  - Parsing metadata JSON kini memprioritaskan `display_name`, `displayName`, `name`, `username`, lalu local-part `nip05` (serta menyimpan `about` sebagai lokasi dan `picture` sebagai avatar).
  - Mencegah placeholder `Pengguna-xxxx` disimpan atau menimpa nama valid, serta menjaga urutan `createdAt` metadata.
  - Menambahkan `setOwnIdentity` agar pesan milik sendiri (termasuk echo relay) selalu menampilkan nama asli dan ditandai `isMine`.
  - Meminta ulang metadata profil yang belum diketahui saat relay terhubung/retry dan memublikasikan profil saat buat/pulihkan/simpan akun.
- Memperbaiki `RircMojibakeTest` dengan mengganti karakter literal non-ASCII di indikator Online/Offline menjadi escape ASCII `\u25CF` dan `\u2022`.
- Mereset penuh tab, profil input, dan state UI saat logout atau ganti akun agar data akun sebelumnya tidak bocor ke sesi berikutnya.

### Peningkatan
- Penyimpanan lokal penuh per akun (`RircLocalChatStore` + perluasan `RircAuthStore`): menyimpan dan memulihkan riwayat pesan channel, pesan optimistic/lokal, DM (beserta `mediaUrl`/`mediaLocalPath`), status log, profil user lengkap, display name, reaksi pesan, status pengiriman, referensi reply (`targetEventId`/`targetPubKey`), tab terbuka (termasuk DM), tab aktif, draft per room, mapping `nick -> pubkey`, serta daftar hapus/sembunyikan/blokir saat aplikasi dibuka ulang.
- Menyimpan state secara otomatis saat `onStop()` (`flushPersistence`) dan menjaga data per-UID tetap aman saat keluar/ganti akun (`clearSession`).

### Build
- Versi aplikasi dinaikkan ke `1.0.4` (`versionCode` 5).

## 1.0.3 (2026-12-29)

### Perbaikan
- Memperbaiki fitur pembaruan aplikasi: endpoint GitHub rilis disamakan ke repo `Sixcy-26/rIRC`, error cek update ditampilkan ke UI (bukan gagal diam-diam), dan parsing URL asset APK diperkuat.
- Gate pembaruan kini menampilkan tombol **Coba Lagi** / **Lanjutkan Sementara** saat cek gagal, dan cek manual memberi status jelas (gagal/sudah terbaru/update tersedia).

### Peningkatan
- Koneksi relay lebih cepat/responsif: timeout koneksi lebih rendah, backoff reconnect dipercepat, polling koneksi diperingan, serta publish/subscribe memicu reconnect saat socket belum siap.
- Pesan publish yang gagal dikirim karena relay belum terhubung kini diantrikan dan dikirim ulang saat socket terbuka (mengurangi pesan hilang saat koneksi belum siap).
- Aplikasi tetap online saat keluar dari app melalui foreground service notifikasi ongoing (`RircConnectionService`).
- Profil/nama pengguna dikenal disimpan lokal per akun agar tidak mudah kembali ke fallback `Pengguna-xxxx`.
- Indikator status **Online/Offline** ditambahkan di daftar pengguna (berbasis aktivitas event terakhir yang terlihat client).

### Build
- Versi aplikasi dinaikkan ke `1.0.3` (`versionCode` 4).

## 1.0.2 (2026-12-29)

### Perbaikan
- Memperbaiki pesan chat yang terkirim kadang hilang sendiri karena pesan optimistic dihapus saat salah satu relay mengembalikan penolakan (`OK false`) pada publish multi-relay.
- Memperbaiki channel yang dibuat/join hilang setelah keluar dan masuk aplikasi dengan menyimpan daftar channel per akun dan memulihkannya saat sesi aktif.
- Saat reconnect/retry, subscription channel dipulihkan untuk semua channel yang tersimpan/aktif (bukan hanya channel aktif).

### Build
- Versi aplikasi dinaikkan ke `1.0.2` (`versionCode` 3).
