# Randooom IRC (rIRC) - Draft Catatan Rilis GitHub

Rilis mandiri **Randooom IRC (rIRC)** (`com.sixcy.randooomirc`), terpisah dari Randooom 2.0.

## Yang termasuk
- UI chat IRC-style Compose (navy/putih/merah, monospace) dengan tab/channel, panel user, command `/me /whois /join /msg /help`, aksi `CUY!!`.
- Nostr: koneksi multi-relay, verifikasi ID/signature (BIP-340), dedupe, reply/reaction/delete (NIP-01/09/10/25), filter client-side, since/limit.
- Signer lokal Nostr di perangkat + vault kunci terisolasi per-UID.
- Onboarding awam: **Buat Akun** / **Masuk Kembali** dengan pemulihan kode cadangan terenkripsi password/PIN (`RIRC_BK1:...`).
- Diagnostik: status relay, counter EVENT/EOSE/OK/CLOSED, since/limit, salin ID pengguna.
- Privasi: tanpa logging nsec/password/PIN/kode cadangan/payload sensitif; state lokal dipisah per UID.

## Catatan distribusi
- Rilis untuk distribusi GitHub (APK). **Tanpa klaim App Store / Play Store**.
