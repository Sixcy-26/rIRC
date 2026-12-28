# rIRC v0.1.0 (Draft)

Rilis mandiri awal **rIRC** (`com.sixcy.randooomirc`) — aplikasi terpisah dari Randooom 2.0.

## Fitur
- Obrolan **Status / Kanal / DM** dengan pemisahan room.
- Perintah: `/help`, `/me`, `/join`, `/createchannel`, `/msg`, `/whois`, `/profile`, `/setting`.
- Profil & avatar lokal per akun (UID).
- Media chat lokal via `rirc://media/...` (kamera/galeri, pratinjau dalam aplikasi).
- Server obrolan dengan alias tampilan `rirc://srv/...`.
- Notifikasi pesan masuk + getar ritme **CUY** (pengaturan notifikasi/getar/ritme).
- Anti-spam sisi klien.
- Isolasi data per UID dan reset state saat ganti akun.
- Cadangan/pemulihan akun lokal (`RIRC_BK1`).

## Distribusi & Keamanan
- Distribusi **mandiri lewat GitHub Releases** (bukan Google Play Store / App Store).
- Verifikasi file APK dengan SHA-256 sebelum instalasi.
- Kebijakan privasi: `docs/privacy-policy.html`

## SHA-256 APK
| File | SHA-256 |
|---|---|
| `app-debug.apk` | `53CD710052497D67CAF1B0A62839FB3BC7082AEFFFC5838B632810E1DD58FFC0` |

## Catatan
- Build debug untuk pengujian/internal.
- Jangan bagikan cadangan `RIRC_BK1`, sandi/PIN, atau data sensitif akun.
