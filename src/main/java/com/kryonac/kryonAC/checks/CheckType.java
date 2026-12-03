package com.kryonac.kryonAC.checks;

import java.util.HashMap;
import java.util.Map;

/**
 * Enum of every detection check bundled with KryonAC.
 *
 * <p>Each constant carries:</p>
 * <ul>
 *   <li>{@code displayName} — human-readable name shown in alerts</li>
 *   <li>{@code defaultSeverity} — default tier (A / B / C) used when no override is set</li>
 *   <li>{@code checkKind} — {@link CheckKind#LOGIC} for deterministic checks,
 *       {@link CheckKind#HEURISTIC} for probabilistic ones</li>
 * </ul>
 *
 * <p>Use {@link #fromConfigKey(String)} to resolve a config key (e.g. {@code "killaura"})
 * to its enum constant at load-time, instead of scattering {@code valueOf()} calls
 * with manual upper-casing throughout the codebase.</p>
 */
public enum CheckType {

    // ── Packet checks ────────────────────────────────────────────────────────
    WEIRDPACKETS  ("WeirdPackets",   "A", CheckKind.LOGIC),
    TIMER         ("Timer",          "A", CheckKind.LOGIC),
    PHASE         ("Phase",          "A", CheckKind.LOGIC),
    PINGSPOOF     ("Pingspoof",      "B", CheckKind.LOGIC),
    LAGSIMULATION ("LagSimulation",  "A", CheckKind.LOGIC),
    PACKETGUARD   ("PacketGuard",     "A", CheckKind.LOGIC),

    // ── Movement checks ──────────────────────────────────────────────────────
    FLY           ("Fly",            "A", CheckKind.LOGIC),
    SPEED         ("Speed",          "A", CheckKind.LOGIC),
    JUMP          ("Jump",           "A", CheckKind.LOGIC),
    NOFALL        ("NoFall",         "A", CheckKind.LOGIC),
    NOSLOWDOWN    ("NoSlowdown",     "A", CheckKind.LOGIC),
    NOWEB         ("NoWeb",          "B", CheckKind.LOGIC),
    AIRJUMP       ("AirJump",        "A", CheckKind.LOGIC),
    JESUS         ("Jesus",          "A", CheckKind.LOGIC),
    SPIDER        ("Spider",         "A", CheckKind.LOGIC),
    LONGJUMP      ("LongJump",       "A", CheckKind.LOGIC),
    STEP          ("Step",           "A", CheckKind.LOGIC),
    BLINK         ("Blink",          "A", CheckKind.LOGIC),

    // ── Combat checks ────────────────────────────────────────────────────────
    KILLAURA      ("KillAura",       "A", CheckKind.HEURISTIC),
    KILLAURA_AIM  ("KillAuraAim",    "A", CheckKind.HEURISTIC),
    KILLAURA_MULTITARGET ("KillAuraMultiTarget", "A", CheckKind.HEURISTIC),
    REACH         ("Reach",          "A", CheckKind.LOGIC),
    VELOCITY      ("Velocity",       "A", CheckKind.LOGIC),
    AUTOCLICKER   ("AutoClicker",    "A", CheckKind.HEURISTIC),
    AIMASSIST     ("AimAssist",      "A", CheckKind.HEURISTIC),
    CRITICALS     ("Criticals",      "A", CheckKind.LOGIC),
    FASTUSE       ("FastUse",        "A", CheckKind.LOGIC),
    HITBOX        ("Hitbox",         "A", CheckKind.HEURISTIC),
    AUTOARMOR     ("AutoArmor",      "A", CheckKind.HEURISTIC),
    AUTOSOUP      ("AutoSoup",       "A", CheckKind.HEURISTIC),

    // ── World checks ─────────────────────────────────────────────────────────
    SCAFFOLD      ("Scaffold",       "A", CheckKind.HEURISTIC),
    FASTBREAK     ("FastBreak",      "B", CheckKind.LOGIC),
    FASTPLACE     ("FastPlace",      "B", CheckKind.LOGIC),
    NUKER         ("Nuker",          "A", CheckKind.LOGIC),
    AUTOTOOL      ("AutoTool",       "C", CheckKind.HEURISTIC),

    // ── Experimental / misc ──────────────────────────────────────────────────
    TPCLICK       ("TPClick",        "B", CheckKind.HEURISTIC),
    BOTACTING     ("BotActing",      "B", CheckKind.HEURISTIC),
    BLATANT       ("Blatant",        "A", CheckKind.LOGIC),
    GROUNDSPOOF   ("GroundSpoof",    "C", CheckKind.LOGIC),
    FASTLADDER    ("FastLadder",     "A", CheckKind.LOGIC),
    FASTBOW       ("FastBow",        "A", CheckKind.LOGIC),
    INVALIDSPRINT ("InvalidSprint",  "A", CheckKind.LOGIC),
    ANTIFIRE      ("AntiFire",       "A", CheckKind.LOGIC),
    HEADROTATION  ("HeadRotation",   "C", CheckKind.HEURISTIC),
    PREDICTION    ("Prediction",     "A", CheckKind.HEURISTIC);

    // ── Static lookup table ───────────────────────────────────────────────────

    private static final Map<String, CheckType> BY_KEY = new HashMap<>();

    static {
        for (CheckType ct : values()) {
            BY_KEY.put(ct.name().toLowerCase(), ct);
            BY_KEY.put(ct.displayName.toLowerCase(), ct);
        }
    }

    /**
     * Resolve a config key (e.g. {@code "killaura"}, {@code "KillAura"}) to the
     * corresponding {@link CheckType}, or {@code null} if no match is found.
     *
     * @param key the config key or display name (case-insensitive)
     * @return the matching {@link CheckType}, or {@code null}
     */
    public static CheckType fromConfigKey(String key) {
        return key == null ? null : BY_KEY.get(key.toLowerCase());
    }

    // ── Instance fields ───────────────────────────────────────────────────────

    private final String displayName;
    private final String defaultSeverity;
    private final CheckKind checkKind;

    CheckType(String displayName, String defaultSeverity, CheckKind checkKind) {
        this.displayName    = displayName;
        this.defaultSeverity = defaultSeverity;
        this.checkKind      = checkKind;
    }

    /** Human-readable name displayed in staff alerts. */
    public String getDisplayName()    { return displayName; }

    /** Config key used in detections.yml (e.g. "killauraaim", "fly"). */
    public String getConfigKey()      { return displayName.toLowerCase(); }

    /** Default severity tier: {@code "A"} (critical), {@code "B"} (medium), {@code "C"} (low). */
    public String getDefaultSeverity() { return defaultSeverity; }

    /** Whether this check uses hard logic ({@link CheckKind#LOGIC}) or probability ({@link CheckKind#HEURISTIC}). */
    public CheckKind getCheckKind()   { return checkKind; }

    // ── Nested enum ──────────────────────────────────────────────────────────

    /**
     * Categorizes a check by its detection strategy.
     *
     * <ul>
     *   <li>{@link #LOGIC} — deterministic; fires only when a rule is provably broken</li>
     *   <li>{@link #HEURISTIC} — probabilistic; accumulates evidence before flagging</li>
     * </ul>
     */
    public enum CheckKind {
        /** Deterministic, rule-based detection. */
        LOGIC("Logic"),
        /** Pattern / statistical detection. */
        HEURISTIC("Heuristic");

        private final String displayName;

        CheckKind(String displayName) { this.displayName = displayName; }

        /** @return formatted name for use in alerts and logs */
        public String getDisplayName() { return displayName; }
    }
}
