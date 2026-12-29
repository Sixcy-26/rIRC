package com.sixcy.randooomirc.nostr

/**
 * Kontrak Nostr untuk rIRC (standalone).
 *
 * Mapping kind/tag (asumsi awal, bisa disesuaikan saat integrasi relay nyata):
 * - kind 0  : metadata profil (NIP-01) -> nama tampilan/avatar untuk /whois.
 * - kind 1  : pesan teks channel/feed (NIP-01). Tag:
 *             ["t", "<channel>"] untuk channel ala topik,
 *             ["e", "<event-id>", "<relay-hint>", "reply"|"root"] untuk balasan/thread (NIP-10),
 *             ["p", "<pubkey>"] untuk mention/target balasan.
 * - kind 5  : permintaan hapus (NIP-09). Tag ["e", "<event-id>"].
 *             Catatan: hanya diterapkan jika event delete ditandatangani pubkey yang sama.
 * - kind 7  : reaksi (NIP-25). Tag ["e", "<event-id-target>"], ["p", "<pubkey-target>"].
 * - kind 9735 opsional masa depan: zap receipt (NIP-57) hanya untuk tampilan, bukan pembayaran.
 *
 * Asumsi NIP:
 * - NIP-01: format event dasar, subscription REQ/EVENT/CLOSE.
 * - NIP-10: marker reply/thread (dipakai ringan; fallback ke tag "e" terakhir bila relay lama).
 * - NIP-09: delete event (client-side delete/hide berdasarkan author yang sama).
 * - NIP-25: reaction ringan.
 * - NIP-19: npub/nsec/note hanya untuk tampilan diagnostik/import; tidak disimpan mentah tanpa kebutuhan.
 *
 * Batasan keamanan/perilaku:
 * - Verifikasi id+signature sebelum event masuk state.
 * - Deduplikasi berdasarkan event id (canonicalKey).
 * - Moderasi relay publik = filter client-side ("Sembunyikan untuk saya"), bukan klaim kick/ban paksa.
 */
object NostrKinds {
    const val METADATA = 0
    const val TEXT_NOTE = 1
    const val DM_ENCRYPTED = 4
    const val DELETE = 5
    const val REACTION = 7
}

object NostrTags {
    const val EVENT = "e"
    const val PUBKEY = "p"
    const val TOPIC = "t"
    const val RELAY = "r"
}

object RircNostrDefaults {
    val DEFAULT_RELAYS = listOf(
        "wss://relay.damus.io",
        "wss://nos.lol",
        "wss://relay.nostr.band",
    )

    const val DEFAULT_CHANNEL = "indonesia"
    const val MAX_TIMELINE_LIMIT = 100
    const val DEFAULT_SINCE_SECONDS: Long = 60L * 60L * 2L // 2 jam terakhir untuk beban ringan.
}