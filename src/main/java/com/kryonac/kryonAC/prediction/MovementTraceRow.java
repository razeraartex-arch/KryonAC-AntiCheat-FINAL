package com.kryonac.kryonAC.prediction;

/**
 * One row of the movement trace: a flying packet together with the server's view of the player at the moment it was
 * handled and the verdict the prediction engine gave it. {@link #COLUMNS} and {@link #values()} list the same
 * columns in the same order; the table, its migration and the insert are all generated from them.
 */
public final class MovementTraceRow {

    /** Column name and SQL definition, in {@link #values()} order. */
    public static final String[][] COLUMNS = {
            // identity and timing
            {"uuid", "VARCHAR(36) NOT NULL"}, {"name", "VARCHAR(16) NOT NULL"}, {"world", "VARCHAR(64) DEFAULT ''"},
            {"session_id", "BIGINT DEFAULT 0"}, {"timestamp", "BIGINT NOT NULL"}, {"tick", "INT DEFAULT 0"},
            {"dt_ms", "REAL DEFAULT 0"}, {"batch_index", "INT DEFAULT 0"}, {"batch_size", "INT DEFAULT 0"},
            {"packet_type", "VARCHAR(12) DEFAULT ''"}, {"ping", "INT DEFAULT 0"}, {"tps", "REAL DEFAULT 20"},
            // position and this tick's displacement
            {"x", "REAL"}, {"y", "REAL"}, {"z", "REAL"}, {"yaw", "REAL"}, {"pitch", "REAL"},
            {"dx", "REAL DEFAULT 0"}, {"dy", "REAL DEFAULT 0"}, {"dz", "REAL DEFAULT 0"}, {"h", "REAL DEFAULT 0"},
            // ground and inputs
            {"on_ground", "INT DEFAULT 0"}, {"server_ground", "INT DEFAULT 0"},
            {"w", "INT DEFAULT 0"}, {"a", "INT DEFAULT 0"}, {"s", "INT DEFAULT 0"}, {"d", "INT DEFAULT 0"},
            {"jump", "INT DEFAULT 0"}, {"sneak", "INT DEFAULT 0"}, {"sprint", "INT DEFAULT 0"},
            {"sprint_key", "INT DEFAULT 0"}, {"sprint_entity", "INT DEFAULT 0"},
            {"lmb", "INT DEFAULT 0"}, {"rmb", "INT DEFAULT 0"},
            // blocks around the player
            {"friction", "REAL DEFAULT 0.6"},
            {"below_block", "VARCHAR(48) DEFAULT ''"}, {"below_dist", "REAL DEFAULT -1"},
            {"feet_block", "VARCHAR(48) DEFAULT ''"}, {"head_block", "VARCHAR(48) DEFAULT ''"},
            {"ahead_block", "VARCHAR(48) DEFAULT ''"}, {"ahead_up_block", "VARCHAR(48) DEFAULT ''"},
            {"h_collision", "INT DEFAULT 0"},
            // player state
            {"gamemode", "VARCHAR(16) DEFAULT ''"},
            {"flying", "INT DEFAULT 0"}, {"allow_flight", "INT DEFAULT 0"}, {"gliding", "INT DEFAULT 0"},
            {"swimming", "INT DEFAULT 0"}, {"in_water", "INT DEFAULT 0"}, {"in_lava", "INT DEFAULT 0"},
            {"riptide", "INT DEFAULT 0"}, {"vehicle", "INT DEFAULT 0"},
            {"speed_lvl", "INT DEFAULT 0"}, {"jump_lvl", "INT DEFAULT 0"}, {"walk_speed", "REAL DEFAULT 0.1"},
            {"fall_dist", "REAL DEFAULT 0"},
            // external events
            {"since_kb", "INT DEFAULT 0"}, {"since_tp", "INT DEFAULT 0"}, {"no_damage_ticks", "INT DEFAULT 0"},
            // what the prediction engine said about this tick
            {"verdict", "VARCHAR(48) DEFAULT ''"}, {"vh", "REAL DEFAULT 0"}, {"pred_h", "REAL DEFAULT 0"},
            {"off_h", "REAL DEFAULT 0"}, {"pred_dy", "REAL DEFAULT 0"}, {"off_v", "REAL DEFAULT 0"},
            {"mode", "VARCHAR(16) DEFAULT ''"}, {"boost", "INT DEFAULT 0"},
    };

    // identity and timing
    public String uuid = "", name = "", world = "";
    public long sessionId, timestamp;
    public int tick;
    public double dtMs;
    public int batchIndex, batchSize;
    public String packetType = "";
    public int ping;
    public double tps = 20.0;
    // position
    public double x, y, z;
    public float yaw, pitch;
    public double dx, dy, dz, h;
    // ground and inputs
    public boolean onGround, serverGround;
    public boolean forward, left, backward, right, jump, sneak, sprint, sprintKey, sprintEntity, swing, useItem;
    // blocks
    public double friction = 0.6;
    public String belowBlock = "NONE";
    public double belowDistance = -1;
    public String feetBlock = "", headBlock = "", aheadBlock = "", aheadUpBlock = "";
    public boolean horizontalCollision;
    // player state
    public String gamemode = "";
    public boolean flying, allowFlight, gliding, swimming, inWater, inLava, riptide, vehicle;
    public int speedLevel, jumpLevel;
    public double walkSpeed = 0.1, fallDistance;
    // events
    public int sinceKnockback, sinceTeleport, noDamageTicks;
    // verdict
    public String verdict = "";
    public double vh, predictedH, offsetH, predictedDy, offsetV;
    public String mode = "";
    public boolean boost;

    /** The row's values in {@link #COLUMNS} order. */
    public Object[] values() {
        return new Object[]{
                uuid, name, world, sessionId, timestamp, tick, dtMs, batchIndex, batchSize, packetType, ping, tps,
                x, y, z, (double) yaw, (double) pitch, dx, dy, dz, h,
                bit(onGround), bit(serverGround),
                bit(forward), bit(left), bit(backward), bit(right), bit(jump), bit(sneak), bit(sprint),
                bit(sprintKey), bit(sprintEntity), bit(swing), bit(useItem),
                friction, belowBlock, belowDistance, feetBlock, headBlock, aheadBlock, aheadUpBlock,
                bit(horizontalCollision),
                gamemode, bit(flying), bit(allowFlight), bit(gliding), bit(swimming), bit(inWater), bit(inLava),
                bit(riptide), bit(vehicle), speedLevel, jumpLevel, walkSpeed, fallDistance,
                sinceKnockback, sinceTeleport, noDamageTicks,
                verdict, vh, predictedH, offsetH, predictedDy, offsetV, mode, bit(boost),
        };
    }

    private static int bit(boolean value) {
        return value ? 1 : 0;
    }
}
