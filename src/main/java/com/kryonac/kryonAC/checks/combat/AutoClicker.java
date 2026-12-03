package com.kryonac.kryonAC.checks.combat;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class AutoClicker implements Check, Listener {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, AutoClickerData> playerData = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastBlockClick = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastBlockBreak = new ConcurrentHashMap<>();
    private final Map<UUID, org.bukkit.Location> lastBreakLoc = new ConcurrentHashMap<>();

    private static final long BLOCK_CLICK_COOLDOWN = 900;
    private static final long BLOCK_BREAK_COOLDOWN = 2500;
    private static final int CPS_WINDOW_MS = 2000;

    private int extremeCps;
    private int mediumCps;
    private int lowCps;
    private static final int DRAG_CPS = 40;
    private static final double DRAG_STDDEV = 5.0;
    private static final double MEDIUM_STDDEV_MIN = 2.0;
    private static final double MEDIUM_STDDEV_MAX = 6.0;
    private static final double LOW_STDDEV = 3.0;
    private static final double BUTTERFLY_RANGE = 15.0;
    private static final double BUTTERFLY_STDDEV = 5.0;
    private static final double REGULAR_JITTER_MAX = 15.0;
    private static final int REGULAR_INTERVALS_REQUIRED = 6;

    public AutoClicker(KryonAC plugin) {
        this.plugin = plugin;
        this.extremeCps = Thresholds.getInt("autoclicker", "max-cps", 30);
        this.mediumCps = Thresholds.getInt("autoclicker", "medium-cps", 14);
        this.lowCps = Thresholds.getInt("autoclicker", "low-cps", 10);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (!enabled) return;
        Action action = event.getAction();
        if (action != Action.LEFT_CLICK_AIR && action != Action.LEFT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (CheckUtils.shouldSkipCombat(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "AutoClicker")) return;
        if (TpsUtil.isCriticalTps()) return;

        // Block clicks (mining) produce unreliable patterns — skip them entirely
        if (action == Action.LEFT_CLICK_BLOCK) {
            lastBlockClick.put(player.getUniqueId(), System.currentTimeMillis());
            return;
        }

        UUID uuid = player.getUniqueId();
        AutoClickerData data = playerData.computeIfAbsent(uuid, k -> new AutoClickerData());
        data.miningFlag = false;
        Long lastBlock = lastBlockClick.get(uuid);
        if (lastBlock != null && System.currentTimeMillis() - lastBlock < BLOCK_CLICK_COOLDOWN) data.miningFlag = true;
        Long lastBreak = lastBlockBreak.get(uuid);
        if (lastBreak != null && System.currentTimeMillis() - lastBreak < BLOCK_BREAK_COOLDOWN) data.miningFlag = true;
        recordClick(player, data);
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        lastBlockBreak.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
        lastBreakLoc.put(event.getPlayer().getUniqueId(), event.getBlock().getLocation());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        playerData.remove(event.getPlayer().getUniqueId());
        lastBlockClick.remove(event.getPlayer().getUniqueId());
        lastBlockBreak.remove(event.getPlayer().getUniqueId());
        lastBreakLoc.remove(event.getPlayer().getUniqueId());
    }

    private void recordClick(Player player, AutoClickerData data) {
        try {
            long now = System.currentTimeMillis();
            data.clickTimes.add(now);
            data.clickTimes.removeIf(time -> now - time > CPS_WINDOW_MS);

            if (data.clickTimes.size() < 5) return;

            // CPS in last 1 second
            int cps = 0;
            long oneSecAgo = now - 1000;
            for (long t : data.clickTimes) {
                if (t >= oneSecAgo) cps++;
            }

            boolean farBreak = false;
            org.bukkit.Location br = lastBreakLoc.get(player.getUniqueId());
            Long lb = lastBlockBreak.get(player.getUniqueId());
            if (br != null && lb != null && System.currentTimeMillis() - lb < 3000) {
                double dx = br.getX() - player.getLocation().getX();
                double dz = br.getZ() - player.getLocation().getZ();
                if (dx*dx + dz*dz > 36) farBreak = true;
            }
            int extremeThresh = data.miningFlag || farBreak ? 45 : extremeCps;
            if (farBreak && cps > extremeCps && cps <= 45) return;
            if (cps > extremeThresh) {
                data.extremeCpsCount++;
                if (data.extremeCpsCount > (data.miningFlag ? 3 : 1)) {
                    flag(player, "CPS: " + cps + " (impossible human rate)", "A");
                    data.extremeCpsCount = 0;
                }
                return;
            } else {
                data.extremeCpsCount = Math.max(0, data.extremeCpsCount - 1);
            }

            List<Long> times = new ArrayList<>(data.clickTimes);
            if (times.size() < 15) return; // Need more samples for statistical analysis

            List<Long> gaps = new ArrayList<>();
            for (int i = 1; i < times.size(); i++) {
                long gap = times.get(i) - times.get(i - 1);
                if (gap > 0 && gap < 500) gaps.add(gap);
            }
            if (gaps.size() < 10) return;

            double avg = gaps.stream().mapToLong(Long::longValue).average().orElse(0);
            if (avg <= 0) return;

            double variance = 0;
            for (long g : gaps) variance += Math.pow(g - avg, 2);
            variance /= gaps.size();
            double stdDev = Math.sqrt(variance);

            // Classify click type (Regular/Butterfly/Jitter/Drag)
            String clickType = classifyClickType(gaps, cps, stdDev);

            // --- Statistical Analysis (Perfectionize) ---
            // Coefficient of Variation
            double cv = stdDev / avg;

            // Kurtosis (measure of "tailedness" - uniform distributions have kurtosis ~1.8)
            double kurtosis = 0;
            for (long g : gaps) {
                double z = (g - avg) / stdDev;
                kurtosis += Math.pow(z, 4);
            }
            kurtosis /= gaps.size();

            // Outlier ratio (% of intervals > 2 std dev from mean)
            int outliers = 0;
            for (long g : gaps) {
                if (Math.abs(g - avg) > 2 * stdDev) outliers++;
            }
            double outlierRatio = (double) outliers / gaps.size();

            double cvThresh = data.miningFlag ? 0.06 : 0.1;
            double kurtThresh = data.miningFlag ? 1.8 : 2.5;
            boolean statisticalBot = (cv < cvThresh && kurtosis < kurtThresh && outlierRatio < 0.02);
            if (statisticalBot && gaps.size() >= (data.miningFlag ? 22 : 15)) {
                data.statisticalViolations++;
                if (data.statisticalViolations > (data.miningFlag ? 5 : 3)) {
                    flag(player, String.format("[" + clickType + "] Statistical bot: CV=%.3f, Kurtosis=%.2f, Outliers=%.1f%%",
                            cv, kurtosis, outlierRatio * 100), "B");
                    data.statisticalViolations = 0;
                }
            } else {
                data.statisticalViolations = Math.max(0, data.statisticalViolations - 1);
            }

            // Medium CPS with low deviation = auto-clicker (not butterfly)
            if (cps >= mediumCps && cps < extremeCps && stdDev >= MEDIUM_STDDEV_MIN && stdDev < MEDIUM_STDDEV_MAX) {
                if (!isButterflyClick(gaps, stdDev)) {
                    data.mediumCpsViolations++;
                    if (data.mediumCpsViolations > 3) {
                        flag(player, "[" + clickType + "] CPS " + cps + " with deviation " + String.format("%.1f", stdDev)
                                + "ms", "B");
                        data.mediumCpsViolations = 0;
                    }
                } else {
                    data.mediumCpsViolations = Math.max(0, data.mediumCpsViolations - 1);
                }
            } else {
                data.mediumCpsViolations = Math.max(0, data.mediumCpsViolations - 1);
            }

            // Low CPS with extremely low std dev = perfect autoclicker
            if (cps >= lowCps && cps < mediumCps && stdDev < LOW_STDDEV) {
                data.lowCpsViolations++;
                if (data.lowCpsViolations > 4) {
                    flag(player, "[" + clickType + "] Perfect CPS pattern (StdDev: " + String.format("%.1f", stdDev)
                            + "ms, CPS: " + cps + ")", "C");
                    data.lowCpsViolations = 0;
                }
            } else {
                data.lowCpsViolations = Math.max(0, data.lowCpsViolations - 1);
            }

            int dragNeed = data.miningFlag ? 4 : 2;
            double dragStd = data.miningFlag ? 3.0 : DRAG_STDDEV;
            if (cps > DRAG_CPS && stdDev < dragStd) {
                data.dragClickViolations++;
                if (data.dragClickViolations > dragNeed) {
                    flag(player, "[" + clickType + "] Drag-clicking (CPS: " + cps
                            + ", StdDev: " + String.format("%.1f", stdDev) + "ms)", "A");
                    data.dragClickViolations = 0;
                }
            } else {
                data.dragClickViolations = Math.max(0, data.dragClickViolations - 1);
            }

            int pingMs = player.getPing();
            double pingBonus = Math.min(15.0, pingMs * 0.04);
            double tpsBonus = Math.max(0, (20.0 - TpsUtil.getTps()) * 0.5);
            double miningPenalty = data.miningFlag ? 20.0 : 0;
            double effectiveJitter = REGULAR_JITTER_MAX + pingBonus + tpsBonus + miningPenalty;
            int reqRegular = data.miningFlag ? 12 : REGULAR_INTERVALS_REQUIRED;
            int regularIntervals = countRegularIntervals(gaps, effectiveJitter);
            if (regularIntervals >= reqRegular) {
                data.regularIntervalCount++;
                if (data.regularIntervalCount > (data.miningFlag ? 6 : 4)) {
                    flag(player, "[" + clickType + "] Regular click intervals (" + regularIntervals + " gaps with jitter < "
                            + String.format("%.0f", effectiveJitter) + "ms)", "A");
                    data.regularIntervalCount = 0;
                }
            } else {
                data.regularIntervalCount = Math.max(0, data.regularIntervalCount - 1);
            }
            int reqConsistent = data.miningFlag ? 10 : 6;
            int consistentPairs = countConsistentGapPairs(gaps, effectiveJitter);
            if (consistentPairs >= reqConsistent) {
                data.consistentPatternCount++;
                if (data.consistentPatternCount > (data.miningFlag ? 6 : 4)) {
                    flag(player, "[" + clickType + "] Consistent click pattern (" + consistentPairs
                            + " gap pairs within " + String.format("%.0f", effectiveJitter) + "ms)", "B");
                    data.consistentPatternCount = 0;
                }
            } else {
                data.consistentPatternCount = Math.max(0, data.consistentPatternCount - 1);
            }

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] AutoClicker error for " + player.getName() + ": " + e.getMessage());
        }
    }

    private boolean isButterflyClick(List<Long> gaps, double stdDev) {
        if (gaps.size() < 4) return false;
        long maxGap = gaps.stream().mapToLong(Long::longValue).max().orElse(0);
        long minGap = gaps.stream().mapToLong(Long::longValue).min().orElse(0);
        double range = maxGap - minGap;
        return range > BUTTERFLY_RANGE && stdDev > BUTTERFLY_STDDEV;
    }

    private String classifyClickType(List<Long> gaps, double cps, double stdDev) {
        if (gaps.size() < 4) return "?";
        double avgFirst = 0;
        int firstN = Math.min(3, gaps.size());
        for (int i = 0; i < firstN; i++) avgFirst += gaps.get(i);
        avgFirst /= firstN;
        double avgLast = 0;
        for (int i = Math.max(0, gaps.size() - 3); i < gaps.size(); i++) avgLast += gaps.get(i);
        avgLast /= Math.min(3, gaps.size());
        boolean fastStart = avgLast > 0 && avgFirst < avgLast * 0.7;
        if (cps >= 20 && stdDev < 8) return "Drag";
        if (fastStart && cps >= 14 && stdDev < 8) return "Butterfly";
        if (fastStart) return "Jitter";
        return "Regular";
    }

    private int countRegularIntervals(List<Long> gaps, double jitterThreshold) {
        int count = 0;
        for (int i = 1; i < gaps.size(); i++) {
            long diff = Math.abs(gaps.get(i) - gaps.get(i - 1));
            if (diff <= jitterThreshold) count++;
        }
        return count;
    }

    private int countRegularIntervals(List<Long> gaps) {
        return countRegularIntervals(gaps, REGULAR_JITTER_MAX);
    }

    private int countConsistentGapPairs(List<Long> gaps, double jitterThreshold) {
        int pairs = 0;
        for (int i = 1; i < gaps.size(); i++) {
            long diff = Math.abs(gaps.get(i) - gaps.get(i - 1));
            if (diff <= jitterThreshold) pairs++;
        }
        return pairs;
    }

    private int countConsistentGapPairs(List<Long> gaps) {
        return countConsistentGapPairs(gaps, REGULAR_JITTER_MAX);
    }

    @Override
    public void flag(Player player, String info, String tier) {
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 1);
    }

    @Override
    public void clearPlayer(UUID uuid) {
        playerData.remove(uuid);
        lastBlockClick.remove(uuid);
        lastBlockBreak.remove(uuid);
        lastBreakLoc.remove(uuid);
    }
    @Override
    public void clearAll() {
        playerData.clear();
        lastBlockClick.clear();
        lastBlockBreak.clear();
        lastBreakLoc.clear();
    }
    @Override
    public boolean isEnabled() { return enabled; }
    @Override
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    @Override
    public CheckType getCheckType() { return CheckType.AUTOCLICKER; }

    private static class AutoClickerData {
        List<Long> clickTimes = Collections.synchronizedList(new ArrayList<>());
        boolean miningFlag = false;
        int extremeCpsCount = 0;
        int mediumCpsViolations = 0;
        int lowCpsViolations = 0;
        int dragClickViolations = 0;
        int regularIntervalCount = 0;
        int statisticalViolations = 0;
        int consistentPatternCount = 0;
    }
}
