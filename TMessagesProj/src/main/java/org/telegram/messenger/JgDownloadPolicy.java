package org.telegram.messenger;

/** JG: bounded request concurrency; native chunks, DC connections and integrity checks unchanged. */
public final class JgDownloadPolicy {
    public static int requests(int mode, int stock, boolean wifi, boolean slow, boolean large) {
        return requests(mode, stock, wifi, slow, large, 128 * 1024);
    }

    // JG: bound extra in-flight data, not just request count. Never lower a larger
    // upstream budget on a fast network or exceed it through a subscription override.
    public static int requests(int mode, int stock, boolean wifi, boolean slow, boolean large, int chunkBytes) {
        if (mode == 0 || !large || mode < 0 || mode > 3) return stock;
        if (slow) return Math.min(stock, 2);
        if (mode == 2 && !wifi) return stock;
        if (chunkBytes <= 0) return stock;
        int ceiling = Math.min(32, ((mode == 3 ? 8 : 4) * 1024 * 1024) / chunkBytes);
        if (stock >= ceiling) return stock;
        return Math.min(ceiling, stock + Math.max(2, mode == 3 ? stock : stock / 2));
    }
    private JgDownloadPolicy() {}
}
