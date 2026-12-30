package com.modern.overlayinfo;

/**
 * Phase 6 modularization: pure lyric-cache TTL policy extracted
 * from Lyrics. Storage stays in Lyrics; Lyrics keeps delegates.
 */
final class LyricsCache {
    private LyricsCache() {}
// Cache auto-delete: 1 / 7 / 30 days, 0 = never. Default 30.
static final int CACHE_TTL_DEFAULT_DAYS = 30;
static int sanitizeCacheTtlDays(int days) {
    return days == 1 || days == 7 || days == 30 || days == 0
            ? days : CACHE_TTL_DEFAULT_DAYS;
}
static int cacheTtlDays(Store store) {
    return sanitizeCacheTtlDays(store.getInt("lyrics_cache_ttl_days",
            CACHE_TTL_DEFAULT_DAYS));
}
static boolean cacheExpired(long atMs, long nowMs, int ttlDays) {
    if (ttlDays <= 0) return false; // never
    if (atMs <= 0) return true; // legacy entry, no timestamp
    return nowMs - atMs >= ttlDays * 24L * 3600 * 1000;
}
static String cacheTtlLabel(int days) {
    return days <= 0 ? "Never" : days == 1 ? "1 day" : days + " days";
}
}
