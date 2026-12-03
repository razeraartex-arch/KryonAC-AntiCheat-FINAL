package com.kryonac.kryonAC.combat;

import com.kryonac.kryonAC.data.PlayerData;
import com.kryonac.kryonAC.prediction.ClientMovementState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/**
 * Validates combat using attack packets recorded by {@link com.kryonac.kryonAC.prediction.PacketInputTracker}.
 */
public final class CombatPacketValidator {

    private CombatPacketValidator() {}

    public static final long ATTACK_PACKET_WINDOW_MS = 120;

    public record AttackValidation(
            boolean valid,
            String reason,
            double rayDistance,
            boolean hadAttackPacket
    ) {}

    public static AttackValidation validateHit(Player attacker, LivingEntity target, PlayerData data, double maxReach) {
        if (data == null) {
            return new AttackValidation(true, "no-data", 0, false);
        }

        ClientMovementState cms = data.clientMovement;
        int targetId = target.getEntityId();
        long now = System.currentTimeMillis();
        boolean hadPacket = cms.lastAttackEntityId == targetId
                && now - cms.lastAttackPacketMs <= ATTACK_PACKET_WINDOW_MS;

        if (!hadPacket) {
            return new AttackValidation(false, "no-attack-packet", 0, false);
        }

        double ex = cms.lastAttackX;
        double ey = cms.lastAttackY;
        double ez = cms.lastAttackZ;
        double yaw = Math.toRadians(cms.lastAttackYaw);
        double pitch = Math.toRadians(cms.lastAttackPitch);
        double dx = -Math.sin(yaw) * Math.cos(pitch);
        double dy = -Math.sin(pitch);
        double dz = Math.cos(yaw) * Math.cos(pitch);

        BoundingBox box = target.getBoundingBox();
        var rayHit = CombatRaycast.rayHitDistance(ex, ey, ez, dx, dy, dz, box, maxReach + 0.5);

        if (rayHit.isEmpty()) {
            double dist = CombatRaycast.distanceToBox(ex, ey, ez, box);
            if (dist > maxReach + 0.15) {
                return new AttackValidation(false, "packet-ray-miss dist=" + String.format("%.3f", dist), dist, true);
            }
            return new AttackValidation(true, "packet-fallback", dist, true);
        }

        double dist = rayHit.get();
        if (dist > maxReach + 0.1) {
            return new AttackValidation(false, "packet-reach dist=" + String.format("%.3f", dist), dist, true);
        }

        return new AttackValidation(true, "packet-ok", dist, true);
    }

    public static boolean entityIdMatches(Entity target, PlayerData data) {
        if (data == null) return false;
        return data.clientMovement.lastAttackEntityId == target.getEntityId();
    }
}
