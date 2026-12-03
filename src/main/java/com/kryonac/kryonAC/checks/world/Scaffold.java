package com.kryonac.kryonAC.checks.world;

import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.checks.Check;
import com.kryonac.kryonAC.checks.CheckType;
import com.kryonac.kryonAC.checks.DetectionSource;
import com.kryonac.kryonAC.checks.PacketCheck;
import com.kryonac.kryonAC.prediction.DetectionLayer;
import com.kryonac.kryonAC.utils.CheckUtils;
import com.kryonac.kryonAC.utils.ExemptionUtils;
import com.kryonac.kryonAC.utils.Thresholds;
import com.kryonac.kryonAC.utils.TpsUtil;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class Scaffold implements Check, Listener, PacketCheck {

    private final KryonAC plugin;
    private boolean enabled = true;
    private final Map<UUID, ScaffoldData> bukkitData = new ConcurrentHashMap<>();
    private final Map<UUID, ScaffoldData> packetData = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastPacketPlacement = new ConcurrentHashMap<>();

    private int aViolations;
    private double geometricTolerance;
    private double instantRotThreshold;
    private float topFaceMaxPitch;
    private int sprintPlacementThreshold;
    private int extremeBps;
    private int bViolations;
    private double minAngleStddev;
    private double minTimingStddev;
    private int highBps;
    private float lookDownThreshold;
    private int cViolations;
    private int moderateBps;
    private float yawNoRotThreshold;
    private float pitchTowerThreshold;
    private long sessionTimeout;
    private int sessionMinBlocks;
    private int sessionWindowMs;
    private int crosshairHistory;
    private double crosshairCone;
    private int sessionVarianceMin;
    private int pingLimit;
    private int highPing;
    private float lookUpThreshold;
    private double speedBridgeDot;
    private double speedBridgeHs;
    private double potionSpeedFactor;
    private int lookDownBurstMin;
    private int lookDownBurstMax;
    private int dedupWindowMs;

    public Scaffold(KryonAC plugin) {
        this.plugin = plugin;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.aViolations = Thresholds.getInt("scaffold", "a-violations", 3);
        this.geometricTolerance = Thresholds.get("scaffold", "geometric-tolerance", 35.0);
        this.instantRotThreshold = Thresholds.get("scaffold", "instant-rot-threshold", 30.0);
        this.topFaceMaxPitch = (float) Thresholds.get("scaffold", "top-face-max-pitch", 45.0);
        this.sprintPlacementThreshold = Thresholds.getInt("scaffold", "sprint-placement-threshold", 3);
        this.extremeBps = Thresholds.getInt("scaffold", "extreme-bps", 16);
        this.bViolations = Thresholds.getInt("scaffold", "b-violations", 4);
        this.minAngleStddev = Thresholds.get("scaffold", "min-angle-stddev", 0.5);
        this.minTimingStddev = Thresholds.get("scaffold", "min-timing-stddev", 15.0);
        this.highBps = Thresholds.getInt("scaffold", "high-bps", 12);
        this.lookDownThreshold = (float) Thresholds.get("scaffold", "look-down-threshold", 80.0);
        this.cViolations = Thresholds.getInt("scaffold", "c-violations", 7);
        this.moderateBps = Thresholds.getInt("scaffold", "moderate-bps", 9);
        this.yawNoRotThreshold = (float) Thresholds.get("scaffold", "yaw-no-rot-threshold", 0.5);
        this.pitchTowerThreshold = (float) Thresholds.get("scaffold", "pitch-tower-threshold", 65.0);
        this.sessionTimeout = Thresholds.getLong("scaffold", "session-timeout", 4000L);
        this.sessionMinBlocks = Thresholds.getInt("scaffold", "session-min-blocks", 3);
        this.sessionWindowMs = Thresholds.getInt("scaffold", "session-window-ms", 3000);
        this.crosshairHistory = Thresholds.getInt("scaffold", "crosshair-history", 5);
        this.crosshairCone = Thresholds.get("scaffold", "crosshair-cone", 20.0);
        this.sessionVarianceMin = Thresholds.getInt("scaffold", "session-variance-min", 10);
        this.pingLimit = Thresholds.getInt("scaffold", "ping-limit", 500);
        this.highPing = Thresholds.getInt("scaffold", "high-ping", 150);
        this.lookUpThreshold = (float) Thresholds.get("scaffold", "look-up-threshold", -30.0);
        this.speedBridgeDot = Thresholds.get("scaffold", "speed-bridge-dot", -0.2);
        this.speedBridgeHs = Thresholds.get("scaffold", "speed-bridge-hs", 0.05);
        this.potionSpeedFactor = Thresholds.get("scaffold", "potion-speed-factor", 0.2);
        this.lookDownBurstMin = Thresholds.getInt("scaffold", "look-down-burst-min", 3);
        this.lookDownBurstMax = Thresholds.getInt("scaffold", "look-down-burst-max", 2);
        this.dedupWindowMs = Thresholds.getInt("scaffold", "dedup-window-ms", 50);
    }

    // ============================= BUKKIT =============================

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (isExcluded(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "Scaffold")) return;
        UUID uuid = player.getUniqueId();
        // PacketEvents is primary — skip Bukkit duplicate when packet already handled placement
        if (DetectionLayer.isPacketPrimaryEnabled(plugin)) {
            Long lastPkt = lastPacketPlacement.get(uuid);
            if (lastPkt != null && System.currentTimeMillis() - lastPkt < dedupWindowMs) return;
        }
        Long last = lastPacketPlacement.get(uuid);
        if (last != null && System.currentTimeMillis() - last < dedupWindowMs) return;
        Block against = event.getBlockAgainst();
        if (against == null) return;
        BlockFace face = getPlacementFace(against, event.getBlockPlaced());
        Location loc = player.getLocation();
        ScaffoldData data = bukkitData.computeIfAbsent(uuid, k -> new ScaffoldData());
        recordRotation(loc, data);
        processPlacement(player, event.getBlockPlaced(), against, face, loc, data, DetectionSource.BUKKIT_FALLBACK);
    }

    // ============================= PACKET EVENTS (primary) =============================

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!enabled) return;
        if (TpsUtil.isCriticalTps()) return;
        Player player = (Player) event.getPlayer();
        if (player == null) return;
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (isExcluded(player)) return;
        if (CheckUtils.shouldSkipBedrock(player, "Scaffold")) return;
        if (event.getPacketType() != PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) return;
        var wrapper = new WrapperPlayClientPlayerBlockPlacement(event);
        var pos = wrapper.getBlockPosition();
        var peFace = wrapper.getFace();
        BlockFace face = toBukkitFace(peFace);
        int px = pos.getX(), py = pos.getY(), pz = pos.getZ();
        UUID uuid = player.getUniqueId();
        lastPacketPlacement.put(uuid, System.currentTimeMillis());
        Block placed = player.getWorld().getBlockAt(px, py, pz);
        Block against = player.getWorld().getBlockAt(
                px + face.getModX(), py + face.getModY(), pz + face.getModZ());
        Location loc = player.getLocation();
        ScaffoldData data = packetData.computeIfAbsent(uuid, k -> new ScaffoldData());
        recordRotation(loc, data);
        processPlacement(player, placed, against, face, loc, data, DetectionSource.PACKET_EVENTS);
    }

    // ============================= MOVE TRACKING =============================

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!enabled) return;
        Player p = event.getPlayer();
        ScaffoldData bd = bukkitData.get(p.getUniqueId());
        if (bd != null) recordRotation(event.getTo(), bd);
        ScaffoldData pd = packetData.get(p.getUniqueId());
        if (pd != null) recordRotation(event.getTo(), pd);
    }

    private void recordRotation(Location loc, ScaffoldData d) {
        if (loc == null) return;
        float y = loc.getYaw(), p = loc.getPitch();
        if (d.lastMoveYaw != Float.MIN_VALUE) {
            float dy = Math.abs(y - d.lastMoveYaw);
            if (dy > 180) dy = 360 - dy;
            d.lastYawDelta = dy;
            d.lastPitchDelta = Math.abs(p - d.lastMovePitch);
        }
        d.lastMoveYaw = y;
        d.lastMovePitch = p;
        Vector dir = loc.getDirection();
        if (d.crosshair.size() >= crosshairHistory) d.crosshair.pollFirst();
        d.crosshair.add(new float[]{(float) dir.getX(), (float) dir.getY(), (float) dir.getZ()});
    }

    // ============================= CORE =============================

    private void processPlacement(Player player, Block placed, Block against, BlockFace face,
                                   Location loc, ScaffoldData data, DetectionSource source) {
        try {
            long now = System.currentTimeMillis();
            float pitch = loc.getPitch();
            float yaw = loc.getYaw();
            data.placementTimes.add(now);
            while (!data.placementTimes.isEmpty() && now - data.placementTimes.peekFirst() > 1000L) {
                data.placementTimes.pollFirst();
            }
            int bps = data.placementTimes.size();
            Block belowFeet = loc.getBlock().getRelative(BlockFace.DOWN);
            boolean underFeet = placed.getX() == belowFeet.getX()
                    && placed.getY() == belowFeet.getY()
                    && placed.getZ() == belowFeet.getZ();
            Block underPlaced = placed.getWorld().getBlockAt(placed.getX(), placed.getY() - 1, placed.getZ());
            boolean overAir = underPlaced.getType() == Material.AIR
                    || underPlaced.getType() == Material.CAVE_AIR
                    || underPlaced.getType() == Material.VOID_AIR;
            boolean moving = Math.sqrt(
                    player.getVelocity().getX() * player.getVelocity().getX()
                            + player.getVelocity().getZ() * player.getVelocity().getZ()) > 0.01;
            boolean bridging = underFeet && overAir && moving;
            updateSession(player, data, now, bridging);
            boolean speedBridge = isSpeedBridging(player, bps);

            // Impossible angle (under feet + looking up)
            if (underFeet && pitch < lookUpThreshold) {
                data.impossibleVl++;
                if (data.impossibleVl >= aViolations) {
                    flag(player, "Block under feet while looking up (pitch=" + String.format("%.1f", pitch) + "°)", "A", source);
                    data.impossibleVl = 0;
                }
            } else {
                data.impossibleVl = Math.max(0, data.impossibleVl - 1);
            }

            // Geometric incompatibility (Tier A)
            if (underFeet) {
                checkGeometric(player, against, face, loc, bps, data, source);
            }

            // Instantaneous rotation (Tier A)
            if (!speedBridge) {
                checkInstantRot(player, data, source);
            }

            // Pitch-face mismatch (Tier A)
            if (underFeet) {
                checkPitchFace(player, pitch, face, data, source);
            }

            // Sprint + placement (Tier A)
            if (player.isSprinting()) {
                data.sprintCount++;
                if (data.sprintCount >= sprintPlacementThreshold) {
                    flag(player, "Sprinting while placing (" + data.sprintCount + " consecutive)", "A", source);
                    data.sprintCount = 0;
                }
            } else {
                data.sprintCount = Math.max(0, data.sprintCount - 1);
            }

            // BPS tiers (A/B/C)
            checkBps(player, bps, data, source);

            // Look-down pattern (Tier B)
            if (!speedBridge) {
                checkLookDown(player, pitch, bps, data, source);
            }

            // No yaw rotation (Tier C)
            if (!speedBridge) {
                checkNoYaw(player, yaw, bps, against, data, source);
            }

            // Tower (Tier C)
            if (bps > highBps && placed != null) {
                checkTower(player, placed, pitch, bps, data, source);
            }

            // Session accumulators
            if (data.sessionActive) {
                collectAngles(player, loc, against, face, data);
                if (data.lastPlaceTime > 0) {
                    data.intervals.add(now - data.lastPlaceTime);
                }
                data.lastPlaceTime = now;
                checkCrosshair(player, against, face, loc, data, source);
            }

            if (!data.sessionActive) {
                decayAll(data);
            }

            data.lastYaw = yaw;
            data.lastAgainst = against;
            data.lastPlaceLoc = placed.getLocation();
            data.lastPlaceFace = face;

        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC] Scaffold error for " + player.getName() + ": " + e.getMessage());
        }
    }

    // ============================= SESSION =============================

    private void updateSession(Player player, ScaffoldData data, long now, boolean bridging) {
        if (bridging) {
            if (!data.sessionActive) {
                data.sessionStart = now;
                data.sessionBlocks = 1;
                data.sessionActive = true;
            } else {
                data.sessionBlocks++;
            }
            data.lastActivity = now;
        } else if (data.sessionActive && now - data.lastActivity > sessionTimeout) {
            endSession(player, data, now);
            data.sessionActive = false;
        }
    }

    private void endSession(Player player, ScaffoldData data, long now) {
        if (data.intervals.size() >= sessionVarianceMin) {
            double mean = 0;
            for (long iv : data.intervals) mean += iv;
            mean /= data.intervals.size();
            double var = 0;
            for (long iv : data.intervals) var += (iv - mean) * (iv - mean);
            var /= data.intervals.size();
            double stddev = Math.sqrt(var);
            if (stddev < minTimingStddev && stddev >= 0) {
                data.timingVl++;
                if (data.timingVl >= bViolations) {
                    flag(player, "Mechanical timing (interval stddev=" + String.format("%.1f", stddev)
                            + "ms, " + data.intervals.size() + " blocks)", "B");
                    data.timingVl = 0;
                }
            } else {
                data.timingVl = Math.max(0, data.timingVl - 1);
            }
            data.intervals.clear();
        }
        if (data.angleSamples.size() >= sessionVarianceMin) {
            double my = 0, mp = 0;
            for (float[] a : data.angleSamples) { my += a[0]; mp += a[1]; }
            my /= data.angleSamples.size();
            mp /= data.angleSamples.size();
            double vy = 0, vp = 0;
            for (float[] a : data.angleSamples) { vy += (a[0] - my) * (a[0] - my); vp += (a[1] - mp) * (a[1] - mp); }
            vy /= data.angleSamples.size();
            vp /= data.angleSamples.size();
            double stddev = (Math.sqrt(vy) + Math.sqrt(vp)) / 2.0;
            if (stddev < minAngleStddev && stddev >= 0) {
                data.perfectAimVl++;
                if (data.perfectAimVl >= bViolations) {
                    flag(player, "Too-perfect aim (angle stddev=" + String.format("%.2f", stddev)
                            + "°, " + data.angleSamples.size() + " blocks)", "B");
                    data.perfectAimVl = 0;
                }
            } else {
                data.perfectAimVl = Math.max(0, data.perfectAimVl - 1);
            }
            data.angleSamples.clear();
        }
        data.sessionBlocks = 0;
    }

    // ============================= CHECKS =============================

    private void checkGeometric(Player player, Block against, BlockFace face, Location loc,
                                 int bps, ScaffoldData data, DetectionSource source) {
        if (against == null) return;
        Location eye = loc.clone().add(0, 1.62, 0);
        Location fc = faceCenter(against, face);
        double[] req = CheckUtils.calculateAngle(eye, fc);
        float dy = CheckUtils.smallestAngleDelta((float) req[0], loc.getYaw());
        float dp = Math.abs((float) req[1] - loc.getPitch());
        double tol = geometricTolerance;
        if (player.getPing() > highPing) tol += (player.getPing() - highPing) / 10.0;
        if (dy > tol || dp > tol) {
            data.geoVl++;
            if (data.geoVl >= aViolations) {
                flag(player, "Rotation mismatch (yawOff=" + String.format("%.1f", dy)
                        + "°, pitchOff=" + String.format("%.1f", dp)
                        + ", reqYaw=" + String.format("%.1f", req[0])
                        + ", reqPitch=" + String.format("%.1f", req[1])
                        + ", face=" + face.name() + ")", "A", source);
                data.geoVl = 0;
            }
        } else {
            data.geoVl = Math.max(0, data.geoVl - 1);
            data.lookDownVl = Math.max(0, data.lookDownVl - 1);
        }
    }

    private void checkInstantRot(Player player, ScaffoldData data, DetectionSource source) {
        double thr = instantRotThreshold;
        if (TpsUtil.isLowTps()) thr *= 1.5;
        if (data.lastYawDelta > thr || data.lastPitchDelta > thr) {
            data.instantVl++;
            if (data.instantVl >= aViolations) {
                flag(player, "Instant rotation (yawΔ=" + String.format("%.1f", data.lastYawDelta)
                        + "°, pitchΔ=" + String.format("%.1f", data.lastPitchDelta) + "°)", "A", source);
                data.instantVl = 0;
            }
        } else if (data.lastYawDelta < 5 && data.lastPitchDelta < 5) {
            data.instantVl = Math.max(0, data.instantVl - 1);
        }
    }

    private void checkPitchFace(Player player, float pitch, BlockFace face,
                                 ScaffoldData data, DetectionSource source) {
        boolean bad = false;
        if (face == BlockFace.UP && pitch < topFaceMaxPitch) bad = true;
        else if (face == BlockFace.DOWN && pitch > -topFaceMaxPitch) bad = true;
        if (bad) {
            data.pitchFaceVl++;
            if (data.pitchFaceVl >= aViolations) {
                flag(player, "Pitch-face mismatch (pitch=" + String.format("%.1f", pitch)
                        + "°, face=" + face.name() + ")", "A", source);
                data.pitchFaceVl = 0;
            }
        } else {
            data.pitchFaceVl = Math.max(0, data.pitchFaceVl - 1);
        }
    }

    private void checkBps(Player player, int bps, ScaffoldData data, DetectionSource source) {
        double mult = 1.0;
        if (player.hasPotionEffect(PotionEffectType.SPEED)) {
            int lvl = player.getPotionEffect(PotionEffectType.SPEED).getAmplifier() + 1;
            mult = 1.0 + lvl * potionSpeedFactor;
        }
        int ex = (int) Math.round(extremeBps * mult);
        int hi = (int) Math.round(highBps * mult);
        int mo = (int) Math.round(moderateBps * mult);
        if (bps > ex) {
            data.extremeVl++;
            if (data.extremeVl >= aViolations) {
                flag(player, "Scaffold: " + bps + " BPS (extreme)", "A", source);
                data.extremeVl = 0;
            }
        } else if (bps > hi) {
            data.highVl++;
            if (data.highVl >= bViolations) {
                flag(player, "Scaffold: " + bps + " BPS (high)", "B", source);
                data.highVl = 0;
            }
        } else if (bps > mo) {
            data.moderateVl++;
            if (data.moderateVl >= cViolations) {
                flag(player, "Scaffold: " + bps + " BPS (moderate)", "C", source);
                data.moderateVl = 0;
            }
        } else {
            data.extremeVl = Math.max(0, data.extremeVl - 1);
            data.highVl = Math.max(0, data.highVl - 1);
            data.moderateVl = Math.max(0, data.moderateVl - 1);
        }
    }

    private void checkLookDown(Player player, float pitch, int bps,
                                ScaffoldData data, DetectionSource source) {
        if (pitch > lookDownThreshold) {
            data.lookDownVl++;
            if (data.lookDownVl >= lookDownBurstMin) {
                data.lookDownBursts++;
                if (data.lookDownBursts > lookDownBurstMax && bps > highBps) {
                    flag(player, "Bridge pattern (BPS=" + bps + ", looking down)", "B", source);
                    data.lookDownBursts = 0;
                    data.lookDownVl = 0;
                }
            }
        } else {
            data.lookDownVl = 0;
            data.lookDownBursts = Math.max(0, data.lookDownBursts - 1);
        }
    }

    private void checkNoYaw(Player player, float yaw, int bps, Block against,
                             ScaffoldData data, DetectionSource source) {
        if (data.lastYaw == Float.MIN_VALUE) return;
        float dy = Math.abs(yaw - data.lastYaw);
        if (dy > 180) dy = 360 - dy;
        boolean sameFace = against != null && data.lastAgainst != null
                && against.getX() == data.lastAgainst.getX()
                && against.getY() == data.lastAgainst.getY()
                && against.getZ() == data.lastAgainst.getZ();
        if (dy < yawNoRotThreshold && bps > moderateBps && !sameFace) {
            data.noRotVl++;
            if (data.noRotVl >= cViolations) {
                flag(player, "No yaw rotation (" + data.noRotVl + " placements, BPS=" + bps + ")", "C", source);
                data.noRotVl = 0;
            }
        } else {
            data.noRotVl = Math.max(0, data.noRotVl - 1);
        }
    }

    private void checkTower(Player player, Block placed, float pitch, int bps,
                             ScaffoldData data, DetectionSource source) {
        int exposed = 0;
        Block[] adj = {
                placed.getRelative(1, 0, 0), placed.getRelative(-1, 0, 0),
                placed.getRelative(0, 1, 0), placed.getRelative(0, -1, 0),
                placed.getRelative(0, 0, 1), placed.getRelative(0, 0, -1)
        };
        for (Block b : adj) {
            if (b.getType() == Material.AIR) exposed++;
        }
        if (exposed <= 2 && pitch > pitchTowerThreshold) {
            data.towerVl++;
            if (data.towerVl >= cViolations) {
                flag(player, "Rapid tower (BPS=" + bps + ", pitch=" + String.format("%.0f", pitch) + "°)", "C", source);
                data.towerVl = 0;
            }
        } else {
            data.towerVl = Math.max(0, data.towerVl - 1);
        }
    }

    private void checkCrosshair(Player player, Block against, BlockFace face, Location loc,
                                 ScaffoldData data, DetectionSource source) {
        if (!data.sessionActive) return;
        if (against == null) return;
        if (data.crosshair.size() < 3) return;
        Location fc = faceCenter(against, face);
        Location eye = loc.clone().add(0, 1.62, 0);
        boolean hit = false;
        for (float[] d : data.crosshair) {
            Vector dv = new Vector(d[0], d[1], d[2]);
            Vector tb = fc.toVector().subtract(eye.toVector());
            double ang = Math.toDegrees(dv.angle(tb));
            if (ang < crosshairCone) { hit = true; break; }
        }
        if (!hit) {
            data.crosshairVl++;
            if (data.crosshairVl >= aViolations) {
                flag(player, "Block never in crosshair (" + data.crosshair.size() + " ticks)", "A", source);
                data.crosshairVl = 0;
            }
        } else {
            data.crosshairVl = Math.max(0, data.crosshairVl - 1);
        }
    }

    // ============================= ANGLE COLLECTION =============================

    private void collectAngles(Player player, Location loc, Block against, BlockFace face, ScaffoldData data) {
        if (against == null) return;
        Location eye = loc.clone().add(0, 1.62, 0);
        Location fc = faceCenter(against, face);
        double[] req = CheckUtils.calculateAngle(eye, fc);
        float dy = CheckUtils.smallestAngleDelta((float) req[0], loc.getYaw());
        float dp = Math.abs((float) req[1] - loc.getPitch());
        if (data.angleSamples.size() >= 50) data.angleSamples.pollFirst();
        data.angleSamples.add(new float[]{dy, dp});
    }

    // ============================= HELPERS =============================

    private BlockFace getPlacementFace(Block against, Block placed) {
        int dx = placed.getX() - against.getX();
        int dy = placed.getY() - against.getY();
        int dz = placed.getZ() - against.getZ();
        if (dx == 1) return BlockFace.EAST;
        if (dx == -1) return BlockFace.WEST;
        if (dy == 1) return BlockFace.UP;
        if (dy == -1) return BlockFace.DOWN;
        if (dz == 1) return BlockFace.SOUTH;
        if (dz == -1) return BlockFace.NORTH;
        return BlockFace.UP;
    }

    private Location faceCenter(Block block, BlockFace face) {
        double cx = block.getX() + 0.5, cy = block.getY() + 0.5, cz = block.getZ() + 0.5;
        switch (face) {
            case DOWN:  cy = block.getY(); break;
            case UP:    cy = block.getY() + 1.0; break;
            case NORTH: cz = block.getZ(); break;
            case SOUTH: cz = block.getZ() + 1.0; break;
            case WEST:  cx = block.getX(); break;
            case EAST:  cx = block.getX() + 1.0; break;
        }
        return new Location(block.getWorld(), cx, cy, cz);
    }

    private BlockFace toBukkitFace(com.github.retrooper.packetevents.protocol.world.BlockFace peFace) {
        return BlockFace.valueOf(peFace.name());
    }

    private boolean isSpeedBridging(Player player, int bps) {
        if (bps < moderateBps) return false;
        Vector vel = player.getVelocity();
        double hs = Math.sqrt(vel.getX() * vel.getX() + vel.getZ() * vel.getZ());
        if (hs < speedBridgeHs) return false;
        Vector dir = player.getLocation().getDirection();
        return vel.getX() * dir.getX() + vel.getZ() * dir.getZ() < speedBridgeDot;
    }

    private boolean isExcluded(Player player) {
        if (player.hasPermission("kryonac.bypass")) return true;
        if (player.isDead() || player.isSleeping()) return true;
        if (player.isFlying() || player.isGliding() || player.isInsideVehicle()) return true;
        if (ExemptionUtils.isLevitating(player) || ExemptionUtils.hasSlowFalling(player)) return true;
        if (ExemptionUtils.hasWindChargeNear(player)) return true;
        if (plugin.hasRecentVelocity(player.getUniqueId(), 1500)) return true;
        if (player.getPing() > pingLimit) return true;
        if (player.isSneaking()) return true;
        return !(player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE);
    }

    private void decayAll(ScaffoldData data) {
        data.geoVl = Math.max(0, data.geoVl - 2);
        data.instantVl = Math.max(0, data.instantVl - 2);
        data.pitchFaceVl = Math.max(0, data.pitchFaceVl - 2);
        data.crosshairVl = Math.max(0, data.crosshairVl - 2);
        data.extremeVl = Math.max(0, data.extremeVl - 1);
        data.highVl = Math.max(0, data.highVl - 1);
        data.moderateVl = Math.max(0, data.moderateVl - 1);
        data.lookDownVl = 0;
        data.lookDownBursts = Math.max(0, data.lookDownBursts - 1);
        data.noRotVl = Math.max(0, data.noRotVl - 2);
        data.towerVl = Math.max(0, data.towerVl - 2);
        data.perfectAimVl = Math.max(0, data.perfectAimVl - 1);
        data.timingVl = Math.max(0, data.timingVl - 1);
        data.impossibleVl = Math.max(0, data.impossibleVl - 1);
        data.sprintCount = Math.max(0, data.sprintCount - 1);
    }

    // ============================= TELEPORT =============================

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        ScaffoldData bd = bukkitData.get(uuid);
        if (bd != null) resetData(bd);
        ScaffoldData pd = packetData.get(uuid);
        if (pd != null) resetData(pd);
        lastPacketPlacement.remove(uuid);
    }

    private void resetData(ScaffoldData d) {
        d.placementTimes.clear();
        d.intervals.clear();
        d.angleSamples.clear();
        d.crosshair.clear();
        d.sessionActive = false;
        d.sessionBlocks = 0;
        d.lastPlaceTime = 0;
        d.geoVl = 0; d.instantVl = 0; d.pitchFaceVl = 0;
        d.sprintCount = 0; d.impossibleVl = 0;
        d.extremeVl = 0; d.highVl = 0; d.moderateVl = 0;
        d.lookDownVl = 0; d.lookDownBursts = 0;
        d.noRotVl = 0; d.towerVl = 0; d.crosshairVl = 0;
        d.perfectAimVl = 0; d.timingVl = 0;
        d.lastYaw = Float.MIN_VALUE; d.lastAgainst = null;
        d.lastMoveYaw = Float.MIN_VALUE;
    }

    // ============================= CHECK INTERFACE =============================

    @Override
    public void flag(Player player, String info, String tier) {
        if (player == null) return;
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 1);
    }

    @Override
    public void flag(Player player, String info, String tier, DetectionSource source) {
        if (player == null) return;
        plugin.alertStaff(player, getCheckType().getDisplayName(), tier,
                getCheckType().getCheckKind().getDisplayName(),
                () -> CheckUtils.formatAlertInfo(plugin, player, getCheckType().getDisplayName(), info), 1, source);
    }

    @Override public void clearPlayer(UUID uuid) { bukkitData.remove(uuid); packetData.remove(uuid); lastPacketPlacement.remove(uuid); }
    @Override public void clearAll() { bukkitData.clear(); packetData.clear(); lastPacketPlacement.clear(); }
    @Override public boolean isEnabled() { return enabled; }
    @Override public void setEnabled(boolean enabled) { this.enabled = enabled; }
    @Override public CheckType getCheckType() { return CheckType.SCAFFOLD; }

    // ============================= DATA =============================

    private static class ScaffoldData {
        final Deque<Long> placementTimes = new ArrayDeque<>();
        final Deque<Long> intervals = new ArrayDeque<>();
        final Deque<float[]> angleSamples = new ArrayDeque<>();
        final Deque<float[]> crosshair = new ArrayDeque<>();
        long lastPlaceTime = 0;
        boolean sessionActive = false;
        long sessionStart = 0;
        int sessionBlocks = 0;
        long lastActivity = 0;
        float lastMoveYaw = Float.MIN_VALUE, lastMovePitch = Float.MIN_VALUE;
        float lastYawDelta = 0, lastPitchDelta = 0;
        float lastYaw = Float.MIN_VALUE;
        Block lastAgainst = null;
        Location lastPlaceLoc = null;
        BlockFace lastPlaceFace = null;
        int geoVl = 0, instantVl = 0, pitchFaceVl = 0;
        int sprintCount = 0, impossibleVl = 0;
        int extremeVl = 0, highVl = 0, moderateVl = 0;
        int lookDownVl = 0, lookDownBursts = 0;
        int noRotVl = 0, towerVl = 0, crosshairVl = 0;
        int perfectAimVl = 0, timingVl = 0;
    }
}
