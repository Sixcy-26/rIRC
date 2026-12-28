# Changelog

Semua perubahan penting pada rIRC (`com.sixcy.randooomirc`) dicatat di sini.

## [1.0.1] - 2026-05-13
### Ditambahkan
- Ikon launcher rIRC baru (mark balon `#` + gelombang sinyal, palet navy/putih/merah).
- Bantuan `/help` yang lebih detail dan mudah dipahami.
- README proyek rIRC yang lebih lengkap (fitur, build, privasi, troubleshooting).

### Diubah
- Versi aplikasi naik ke `1.0.1` (`versionCode 2`).
- Tampilan nama pengirim diperbaiki agar tidak menampilkan kode panjang; fallback lebih ramah.
- Mode demo dihapus; state awal lebih bersih.

### Keamanan/Privasi
- Tidak ada data sensitif (kunci privat/sandi/token/backup) yang ditulis ke log.
- Data lokal tetap dipisah per UID.

## [1.0.0] - 2026-05-13
### Awal
- Rilis awal rIRC: Status/Kanal/DM, perintah chat, profil/avatar lokal, media lokal `rirc://media/...`, alias server `rirc://srv/...`, notifikasi + getar ritme CUY, anti-spam, isolasi per UID, cadangan lokal `RIRC_BK1`.
