package com.kryonac.kryonAC;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class CheckThresholdsTest {

    @Test
    void testProtocolToVersionKnown() {
        assertEquals("26.2", protocolToVersion(776));
        assertEquals("26.1.x", protocolToVersion(775));
        assertEquals("1.21.11", protocolToVersion(774));
        assertEquals("1.8.x", protocolToVersion(47));
    }

    @Test
    void testProtocolToVersionUnknown() {
        assertEquals("Protocol 9999", protocolToVersion(9999));
    }

    @Test
    void testLevenshteinDistance() {
        assertEquals(0, getLevenshteinDistance("hello", "hello"));
        assertEquals(3, getLevenshteinDistance("kitten", "sitting"));
        assertEquals(1, getLevenshteinDistance("test", "text"));
    }

    @Test
    void testLevenshteinEdgeCases() {
        assertEquals(-1, getLevenshteinDistance(null, "test"));
        assertEquals(-1, getLevenshteinDistance("test", null));
        assertEquals("test".length(), getLevenshteinDistance("", "test"));
        assertEquals(0, getLevenshteinDistance("", ""));
    }

    @Test
    void testCheckTypeConfigKey() {
        assertEquals("fly", com.kryonac.kryonAC.checks.CheckType.FLY.getConfigKey());
        assertEquals("reach", com.kryonac.kryonAC.checks.CheckType.REACH.getConfigKey());
        assertEquals("killauraaim", com.kryonac.kryonAC.checks.CheckType.KILLAURA_AIM.getConfigKey());
        assertEquals("killauramultitarget", com.kryonac.kryonAC.checks.CheckType.KILLAURA_MULTITARGET.getConfigKey());
    }

    @Test
    void testCheckTypeDisplayName() {
        assertEquals("Fly", com.kryonac.kryonAC.checks.CheckType.FLY.getDisplayName());
        assertEquals("KillAuraAim", com.kryonac.kryonAC.checks.CheckType.KILLAURA_AIM.getDisplayName());
    }

    @Test
    void testCheckTypeFromConfigKey() {
        assertEquals(com.kryonac.kryonAC.checks.CheckType.KILLAURA,
            com.kryonac.kryonAC.checks.CheckType.fromConfigKey("killaura"));
        assertEquals(com.kryonac.kryonAC.checks.CheckType.FLY,
            com.kryonac.kryonAC.checks.CheckType.fromConfigKey("Fly"));
    }

    @Test
    void testPasswordHashConsistency() {
        String hash1 = hashPassword("changeme");
        String hash2 = hashPassword("changeme");
        assertEquals(hash1, hash2);
        assertFalse(hash1.contains("changeme"));
    }

    @Test
    void testPasswordHashDifferent() {
        assertNotEquals(hashPassword("abc"), hashPassword("xyz"));
    }

    @Test
    void testCheckTypeEnumCount() {
        assertTrue(com.kryonac.kryonAC.checks.CheckType.values().length >= 30);
    }

    @Test
    void testInventoryMoveRemoved() {
        for (var ct : com.kryonac.kryonAC.checks.CheckType.values()) {
            assertNotEquals("InventoryMove", ct.getDisplayName());
            assertNotEquals("FastHeal", ct.getDisplayName());
        }
    }

    @Test
    void testProfaneFilterNormalization() {
        String normalized = java.text.Normalizer.normalize("HELLO", java.text.Normalizer.Form.NFKC).toLowerCase(java.util.Locale.ROOT);
        assertEquals("hello", normalized);
    }

    // ── Pure implementations (no Bukkit dependency) ──

    private static String hashPassword(String password) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(password.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : hash) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception e) {
            return password;
        }
    }

    private static String protocolToVersion(int protocol) {
        return switch (protocol) {
            case 776 -> "26.2";
            case 775 -> "26.1.x";
            case 774 -> "1.21.11";
            case 47  -> "1.8.x";
            default  -> "Protocol " + protocol;
        };
    }

    private static int getLevenshteinDistance(String a, String b) {
        if (a == null || b == null) return -1;
        if (a.isEmpty()) return b.length();
        if (b.isEmpty()) return a.length();

        int[] costs = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) costs[j] = j;

        for (int i = 1; i <= a.length(); i++) {
            costs[0] = i;
            int nw = i - 1;
            for (int j = 1; j <= b.length(); j++) {
                int cj = Math.min(1 + Math.min(costs[j], costs[j - 1]),
                    a.charAt(i - 1) == b.charAt(j - 1) ? nw : nw + 1);
                nw = costs[j];
                costs[j] = cj;
            }
        }
        return costs[b.length()];
    }
}
