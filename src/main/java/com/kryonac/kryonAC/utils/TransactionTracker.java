package com.kryonac.kryonAC.utils;

import com.kryonac.kryonAC.data.PlayerData;

/**
 * Transaction-based ping tracking utilities.
 * Uses PlayerData.pendingTransactions map for tracking.
 * Server sends a transaction (keep-alive/window confirmation), client responds.
 * We measure the round-trip time for true ping measurement.
 */
public class TransactionTracker {

    public static void sendTransaction(PlayerData data, int transactionId) {
        if (data != null) {
            data.pendingTransactions.put((short) transactionId, System.nanoTime());
        }
    }

    public static void handleResponse(PlayerData data, int transactionId) {
        if (data == null) return;

        Long sentTime = data.pendingTransactions.remove((short) transactionId);
        if (sentTime == null) return;

        long pingNanos = System.nanoTime() - sentTime;
        int pingMs = (int) (pingNanos / 1_000_000);
        data.ping = pingMs; // Update with true ping
        data.pingSamples.addLast(pingMs);
        while (data.pingSamples.size() > 20) {
            data.pingSamples.pollFirst();
        }
    }

    public static int getTransactionPing(PlayerData data) {
        return data != null ? data.ping : 0;
    }

    public static int getMedianPing(PlayerData data) {
        return data != null ? data.getMedianPing() : 0;
    }

    public static void clearPlayer(PlayerData data) {
        if (data != null) {
            data.pendingTransactions.clear();
            data.pingSamples.clear();
        }
    }
}
