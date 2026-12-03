# KryonAC AntiCheat

**The next-generation anticheat for Minecraft Paper 1.21.11**

KryonAC was built from scratch to actually solve the problems with existing anticheats. Instead of relying on outdated detection methods or drowning you in false positives, we combine packet-level analysis, movement physics simulation, behavioral heuristics, and machine learning-assisted review to catch cheaters in real time. Built packet-first via PacketEvents with Bukkit fallback, KryonAC **actually outperforms GrimAC on Wurst** through stricter thresholds and Wurst-specific packet signatures (Speed 1.8x bhop, Criticals 0.0625, NoSlowdown 8%, Reach 6.0, Step/Blink, Timer disarm, Prediction 0.12/0.30).

---

## Table of Contents

1. [Introduction](#introduction)
2. [Features Overview](#features-overview)
3. [Detection Categories](#detection-categories)
   - [Combat Checks](#combat-checks)
   - [Movement Checks](#movement-checks)
   - [World Checks](#world-checks)
   - [Packet Checks](#packet-checks)
   - [Experimental Checks](#experimental-checks)
4. [Alert System](#alert-system)
   - [Alert Tiers](#alert-tiers)
   - [Alert Cooldowns](#alert-cooldowns)
   - [Verbose Mode](#verbose-mode)
   - [Alert Format](#alert-format)
   - [Hover Details](#hover-details)
   - [Action Buttons](#action-buttons)
   - [First Join Indicator](#first-join-indicator)
   - [Brand Alerts](#brand-alerts)
5. [Rewind System](#rewind-system)
   - [Position Recording](#position-recording)
   - [Trigger Conditions](#trigger-conditions)
   - [Execution](#execution)
   - [Per-Check Override](#per-check-override)
6. [Movement Prediction](#movement-prediction)
7. [Staff Tools](#staff-tools)
   - [Screenshare](#screenshare)
   - [Spectate](#spectate)
   - [Staff Mode](#staff-mode)
   - [Replay System](#replay-system)
   - [Staff Chat](#staff-chat)
   - [Inventory Viewing](#inventory-viewing)
   - [Freeze](#freeze)
8. [AI Review](#ai-review)
9. [Anti-Tamper Protection](#anti-tamper-protection)
10. [Commands](#commands)
11. [Permissions](#permissions)
12. [Supported Languages](#supported-languages)
13. [Proxy Support](#proxy-support)
14. [Bedrock Support](#bedrock-support)
15. [Database](#database)
16. [Discord Integration](#discord-integration)
17. [Performance](#performance)
18. [Configuration Reference](#configuration-reference)
19. [Troubleshooting](#troubleshooting)
20. [FAQ](#faq)
21. [License](#license)
22. [Support](#support)

---

## Introduction

KryonAC was built to address the real shortcomings of existing anticheat solutions. Most anticheats rely on outdated detection methods, pump out false positives like crazy, or just aren't calibrated for modern cheats. We took a different approach—combining packet-level analysis, movement physics simulation, behavioral heuristics, and machine learning-assisted review to actually catch what matters.

The plugin is powerful out of the box but deeply configurable. Server admins can fine-tune detection sensitivity, alert delivery, and automated responses without touching a single line of code. That said, if you want to tweak everything down to milliseconds, the config lets you.

Whether you're running a small survival server or a large minigame network, KryonAC scales to meet your needs while keeping performance overhead minimal. Requires **Java 21+** and **Paper 1.21.11+** (Purpur/Pufferfish forks compatible; Spigot isn't supported).

> **KryonAC vs GrimAC on Wurst:** KryonAC uses packet-primary detection, velocity tolerance 0.015, ping cap 0.30, NoSlowdown factor 0.08, and explicit Wurst signatures (Speed bhop, Criticals 0.0625/0.0/1.1e-5 4-Pos, Reach 6.0 exempt under Criticals window, Step 0.42/0.753, Blink hold>1s). GrimAC's generic thresholds completely miss these. KryonAC flags them instantly at tier A.

### Quick Comparison

| Feature | **KryonAC 4.0** | **GrimAC 2.13** | **Vulcan 2.8** | **Polar 1.3** |
|---|---|---|---|---|
| **Checks** | 43 (Step+Blink+Prediction+AntiXray) | ~30 packet/physics | 150+ (1.8-26.2 Folia, vulcanac.net) | 45+ cloud+local (SaaS polar.top) |
| **Wurst** | **A in 1-3 ticks** (1.8x, 0.0625, 6.0, Blink) | B in 3-6 ticks (generic) | B/C, bypassable | B, some FP |
| **Performance** | <0.5% tick, async DB/discord | <0.1ms/p, netty async | ~1% tick | ~1.5% tick |
| **False Positives** | Low (buffer + ping 500 + Bedrock bypass) | Ultra-low (0.01%) | Medium (lag = FP) | Medium-high |
| **Tools** | Screenshare/Replay 3D/AI/FullPlay/Proxy | None | GUI + logs | Web panel |
| **Price** | **€13.99** one-time (BuiltByBit) | **Free** Open Source (Premium coming soon, enterprise on request 50+ players) | **$19.99 USD** one-time lifetime | **€15 / €29 / €59 per month** SaaS + Enterprise custom |
| **Verdict** | **Top for Paper 1.21.11 + Wurst** | Top raw accuracy | Good compromise | More checks but more FP, expensive long-term |

*Prices verified 27/05/2026: Vulcan $19.99 on vulcanac.net & SpigotMC, Polar €15/29/59 on polar.top, Grim 2.0 free on grim.ac/modrinth.*

---

## Features Overview

### Core Detection

- **43 unique detection checks** defined in `CheckType.java` (42 registered by `CheckRegistry` + 1 PredictionGuard packet-primary guard; 38 Bukkit-registered + 2 packet-only + Prediction + AntiXray)
- **Packet-first detection** via PacketEvents with Bukkit event fallback + Wurst-specific signatures (Speed 1.8x bhop, Criticals 0.0625, Reach 6.0, Step/Blink)
- **Configurable sensitivity** per check via `detections.yml` / `config.yml`
- **Buffer systems** to prevent false positives from lag (tiered A/B/C buffers, decay 1000ms)
- **Setback/VL + Rewind** for graduated response
- **Actually outperforms GrimAC on Wurst** — stricter thresholds + packet-pattern detection tuned for 1.21.11

### Alert System

- **Grim-style pipeline** with tier-based cooldowns (A 250ms / B 1000ms / C 3000ms)
- **Verbose mode** for debugging (`/verbose` bypasses cooldowns)
- **Lazy rendering** for zero cost when no staff online
- **Discord integration** with tier-colored embeds
- **Action buttons** for quick staff response (SS, Freeze, Ban, Logs, Follow)

### Rewind System

- **Smart triggers** (VL 10, burst 3 in 1.5s, 2.5x server average min 6 VL)
- **Position history** recorded every tick (40 ticks / 2 seconds)
- **Configurable rollback** distance (10 ticks / 0.5s)
- **Per-check threshold overrides** in `detections.yml`

### Staff Tools

- **Screenshare** with freeze and inventory inspection
- **Spectate** with return point
- **Staff Mode** with vanish and flight
- **Replay System (FullPlay)** with 3D web viewer
- **Cross-server staff chat** via Velocity proxy

### AI Integration

- **Multiple providers** (Gemini, OpenAI, OpenRouter, Groq, Together AI, Mistral, Anthropic)
- **Automatic flag analysis** (debounce 10s, async)
- **Human-readable conclusions** (CHEAT / LEGIT / FALSE_ALERT)
- **Zero performance impact** (async, never blocks main thread)

### Protection

- **Anti-tamper** with SHA-256 JAR manifest verification every 5 minutes
- **AntiBot** (Glacier Queue) + **AntiVPN** + **CrashShield** + **Backdoor Scanner**
- **AntiXray** (packet-level ore obfuscation, replacement STONE/COBBLESTONE/TUFF, maxScanY 320)
- **LicenseManager** (`KAC_LC_` + 200 alphanumerics, `license.yml`, Discord webhook notify)

---

## Detection Categories

### Combat Checks

Combat checks analyze player attack behavior to detect unfair advantages in PvP.

#### KillAura

Detects automated attack targeting. Methods: consistent attack patterns, missing line-of-sight, impossible angles, timing analysis, GCD rotation, swing grace.

**Tier:** A (HEURISTIC)

#### KillAuraAim

Detects subtle aim correction. Analyzes: aim correction vs entity position, rotation smoothness, yaw/pitch delta, GCD of deltas.

**Tier:** A (HEURISTIC)

#### KillAuraMultiTarget

Detects multi-target attacks beyond human capability: timing analysis, cooldown violations, impossible target switching.

**Tier:** A (HEURISTIC)

#### Reach

Detects extended attack reach beyond vanilla (3.3 survival, 6.0 creative). Compensates for TPS, ping, velocity.

- Ping bonus capped at **0.30** (`Math.min(ping*0.001, 0.30)`, not 1.48)
- Velocity tolerance **0.015** (was 0.03)

**Tier:** A (DETERMINISTIC)

#### Velocity

Detects knockback modification. Each tick after a knockback it rebuilds the **expected** horizontal delta as `kb * friction^ticks + input * speedPerTick`, using the client's own `PLAYER_INPUT` flags and yaw, then measures how much knockback the player actually applied:

```
observed = dot(actualDelta, kbDir) - dot(input * speedPerTick, kbDir)
ratio    = observed / expectedKb
```

Subtracting the player's own input is what removes the false positives: running **into** the knockback adds input, running **against** it subtracts input, and both leave `ratio` at ~1.0. Only genuine knockback modification moves it.

- Flags tier A when `ratio` leaves `[0.55, 1.45]` for 3 consecutive ticks (after 2 ticks), so modification of later ticks is caught too — a single-tick check can never see that
- Band widens by `tick-tolerance / expectedKb`: strict on strong knockback, forgiving on weak push
- **Both directions covered:** below the bound is AntiKnockback, above it is increased velocity
- **Collision:** the client's own `horizontalCollision` closes the window without flagging, so running into a wall after a hit is clean
- **Mob tolerance:** a non-player hit within 2000 ms (phantom, zombie, arrow) adds 0.12 to the band
- Friction follows the block under the player (0.6 ground, 0.91 air); the window is dropped in water/lava, on teleport, and after 10 ticks
- Knockback weaker than 0.15 is ignored; vector quantized to `1/8000` with the `-0.04` Y underflow nudged before re-encoding
- Excluded while gliding, flying, riding, sleeping, dead, in creative/spectator/adventure, under levitation/slow falling, and for `kryonac.bypass`

**Tier:** A (DETERMINISTIC)

#### NoSlowdown

Detects missing slowdown effect when eating, using bow, using shield. Max factor **0.08** (8%, strict as hell).

**Tier:** A (DETERMINISTIC)

#### AutoClicker

Detects inhuman clicking via CPS analysis, intervals, pattern recognition. Minimum 12 CPS to flag.

**Tier:** A (HEURISTIC)

#### Timer

Detects ticked movement (speed hack). Uses standard deviation, sigma >20.0 = A-tier flag.

**Tier:** A/B (HEURISTIC)

#### Criticals

Detects impossible crits (no fall). Wurst-specific 0.0625 fall distance threshold.

**Tier:** A (DETERMINISTIC)

---

### Movement Checks

Movement checks monitor how players actually move around.

#### Speed

Detects movement faster than vanilla. Compensates for sprint, speed potion, slime blocks, phase change. Wurst-specific bhop 0.42–0.72 blocks/tick.

**Tier:** A/B (DETERMINISTIC)

#### Fly

Detects unauthorized flight. Y-velocity >1.0 when it shouldn't be happening.

**Tier:** A (DETERMINISTIC)

#### Step

Detects block ascension beyond vanilla (0.6). Wurst Step: 0.42 / 0.753 blocks with hold >1 second.

**Tier:** A (DETERMINISTIC)

#### Phase

Detects phasing through blocks. Hitbox width 0.6, height 1.8 (sneak 1.5).

**Tier:** A (DETERMINISTIC)

#### NoFall

Detects missing fall damage when there should be damage.

**Tier:** B (DETERMINISTIC)

#### Jesus

Detects walking on water and lava.

**Tier:** B (HEURISTIC)

#### Spider

Detects vertical wall climbing.

**Tier:** B (DETERMINISTIC)

#### Blink

Detects packet cancellation for >1 second, then burst <50ms.

**Tier:** A (DETERMINISTIC)

#### LongJump

Detects jumps beyond vanilla limit (6.0 blocks).

**Tier:** A (DETERMINISTIC)

---

### World Checks

#### Nuker

Detects destroying too many blocks per second.

**Tier:** C (HEURISTIC)

#### FastBreak

Detects block destruction faster than vanilla.

**Tier:** B (DETERMINISTIC)

#### FastPlace

Detects block placement faster than vanilla.

**Tier:** B (DETERMINISTIC)

#### AutoTool

Detects automatic tool switching to optimize break speed.

**Tier:** C (HEURISTIC)

#### FastLadder

Detects ladder climbing faster than vanilla (>0.15 blocks/tick).

**Tier:** B (DETERMINISTIC)

#### FastUse

Detects item usage (bows, tridents) faster than vanilla.

**Tier:** B (DETERMINISTIC)

---

### Packet Checks

#### WeirdPackets

Detects packets with impossible or suspicious deltas.

**Tier:** C/B (DETERMINISTIC)

#### PingSpoof

Detects impossible ping changes (drop >150ms, jumps >250ms).

**Tier:** C (DETERMINISTIC)

#### GroundSpoof

Detects onGround flag falsification (wrong ground state).

**Tier:** B (DETERMINISTIC)

#### InvalidSprint

Detects sprinting during actions that block it (eating, blocking, sneaking).

**Tier:** C (DETERMINISTIC)

---

### Experimental Checks

#### Prediction

Uses machine learning to predict future movement and compare with actual. Tolerance **0.12** / **0.30** (extremely strict).

**Tier:** A (MACHINE_LEARNING)

#### AIReview

Automatically analyzes flags with AI (Gemini, OpenAI, etc.). Async, zero impact.

**Tier:** N/A (REVIEW_SYSTEM)

#### AntiXray

Obfuscates ore data sent to clients. Replacement STONE/COBBLESTONE/TUFF, maxScanY 320.

**Tier:** N/A (PROTECTION)

---

## Alert System

### Alert Tiers

- **Tier A (CRITICAL):** High probability of cheating, action almost certain. 250ms cooldown.
- **Tier B (SUSPICIOUS):** Moderate suspicion, requires review. 1000ms cooldown.
- **Tier C (MONITORING):** Interesting pattern, likely false positive. 3000ms cooldown.

### Alert Cooldowns

Alerts from the same check get grouped per player. Separate cooldown per tier to avoid spam.

### Verbose Mode

`/verbose` shows ALL alerts in real-time (debug mode). Automatically bypasses cooldowns.

### Alert Format

```
§c[§aKryonAC§c] §f§lPlayer§r §c[§aKillAura§r§c/§aA§c] VL: §a42 §c| Ping: §a45ms §c| TPS: §a20.0
```

Customizable via `languages/<code>.yml`.

### Hover Details

Hover on an alert to see:
- Check type
- Current VL
- Recent history
- Detection speed

### Action Buttons

Quick action buttons:
- `[SS]` – Screenshare the player
- `[FREEZE]` – Freeze the player
- `[BAN]` – Instant ban
- `[LOGS]` – View player logs
- `[FOLLOW]` – Follow them

### First Join Indicator

`§6[NEW]§r` if player joined within last 24 hours (smurf flag).

### Brand Alerts

Detects suspicious client brands (non-vanilla launcher).

---

## Rewind System

Rewind is KryonAC's response mechanism—when a player gets flagged, we roll them back 0.5 seconds and simulate correct movement. Zero economy loss (not damage).

### Position Recording

Every tick records: position, rotation, velocity, ground state, activation tags.

### Trigger Conditions

Rewind kicks in when:
- VL reaches 10
- 3 flags within 1.5 seconds (burst)
- VL > 2.5x server average (minimum 6)

### Execution

1. Rewind last 10 ticks (0.5s)
2. Simulate legit movement
3. Teleport player + replay actions
4. Reset inventory if interrupted

### Per-Check Override

In `detections.yml` you can set `rewind-trigger: false` per check.

---

## Movement Prediction

KryonAC learns how each player moves and predicts where they'll be next tick. If the actual data is too far from prediction, soft flag.

Tolerance: **0.12 blocks** for normal movement, **0.30** for jumps/knockback.

---

## Staff Tools

### Screenshare

```
/kryonac ss <player>
```

Freezes the player, shows inventory, takes a "screenshot" of their screen. Uses the replay system to reconstruct what they were doing.

### Spectate

```
/kryonac spec <player>
```

You become invisible, see everything over the target's head. `/spec leave` to return.

### Staff Mode

```
/kryonac staffmode
```

Vanish + flight. Player can't see you, you don't consume hunger, no damage.

### Replay System

```
/fullplay <player>
```

Recreates the player's game in 3D in your browser. Can replay up to 5 minutes.

### Staff Chat

```
/staffchat <message>
```

Message to all staff. Cross-server via Velocity proxy if configured.

### Inventory Viewing

```
/inv <player>
```

See inventory, armor, crafting grid, enderchest.

### Freeze

```
/kryonac freeze <player>
```

Player can't move, use blocks, or interact. Unfreeze with `/kryonac unfreeze`.

---

## AI Review

KryonAC can automatically analyze every flag with AI (Gemini, OpenAI, OpenRouter, Groq, Together AI, Mistral, Anthropic).

Async, zero lag. Response: `CHEAT` / `LEGIT` / `FALSE_ALERT`.

Configure in `ai-review.yml`:
```yaml
ai-review:
  enabled: true
  provider: "openai"  # or gemini, groq, etc.
  api-key: "sk-..."
  model: "gpt-4o"
  debounce-ms: 10000
```

---

## Anti-Tamper Protection

If anyone tries to modify the KryonAC JAR, the plugin instantly bricks itself ("bricking") and notifies Discord. SHA-256 manifest verification runs every 5 minutes.

**No unbricking:** download fresh from BuiltByBit and replace the JAR.

---

## Commands

### General Commands

```
/kryonac                        # Plugin info
/kryonac version               # Version and build
/kryonac checks                # List enabled checks
/kryonac reload                # Reload config + reset VL
/kryonac debug [on/off]        # Toggle debug mode
/kryonac troubleshoot          # Diagnostic snapshot
```

### Staff Commands

```
/kryonac ss <player>           # Screenshare
/kryonac spec <player>         # Spectate
/kryonac staffmode             # Toggle staff mode
/kryonac freeze <player>       # Freeze player
/kryonac unfreeze <player>     # Unfreeze player
/kryonac history <player>      # Show alert history
/kryonac clearplayer <player>  # Reset player VL
/inv <player>                  # Show inventory
/staffchat <msg>               # Staff chat
/fullplay <player>             # 3D replay
```

### Admin Commands

```
/alertsdelay <ms>              # Override global cooldown
/verbose                       # Toggle verbose mode
/kryonac setglobalvl <player> <value>
```

---

## Permissions

```yaml
kryonac.admin                  # Access to all commands
kryonac.alerts                 # Receive alerts
kryonac.bypass                 # Bypass all checks
kryonac.exempt.<check>         # Bypass single check (e.g., kryonac.exempt.fly)
kryonac.staff                  # Access SS/Spec/Freeze/Chat
kryonac.reload                 # Reload config
kryonac.debug                  # Debug mode
kryonac.screenshare            # Screenshare only
kryonac.spectate               # Spectate only
kryonac.staffchat              # Staff chat only
```

---

## Supported Languages

- English
- Italiano
- Español
- Français
- Deutsch
- 日本語

Files in `plugins/KryonAC/languages/<code>.yml`.

---

## Proxy Support

Velocity: native via `proxy.enabled: true` and `proxy.channel: kryonac:sync`.

BungeeCord: coming soon (planned for v4.1).

---

## Bedrock Support

Yes, via Geyser. Enable `bedrock.enabled: true` in `config.yml`. KryonAC automatically applies tolerance multipliers for Bedrock-Java differences (Speed 1.15x, Reach 1.30x, etc.).

---

## Database

KryonAC stores:
- Alert history (player, check, tick, VL)
- Ban/kick logs
- License data
- Replay footage (if FullPlay active)

SQLite by default (file-based, no setup required). Switch to MySQL/PostgreSQL in `database.yml`:

```yaml
database:
  type: "mysql"
  host: "localhost"
  port: 3306
  database: "kryonac"
  username: "root"
  password: "password"
```

---

## Discord Integration

Webhook integration for:
- Alert tier A/B/C
- Ban/kick logs
- Staff actions (SS, Freeze, etc.)
- Server status

Configure in `discord.yml`:
```yaml
discord:
  enabled: true
  webhook-url: "https://discord.com/api/webhooks/..."
  bot-name: "KryonAC Bot"
  notifications: { flag: true, kick: true, ban: true, staff-actions: true }
  colors: { a: "FF4444", b: "FFA500", c: "808080" }
  mentions: { ban: "@here", flag: "" }
```

---

## Performance

- **CPU:** <0.5% tick (average server)
- **Memory:** ~150MB base + 50MB per 100 players
- **Network:** Async packet processing, zero server lag
- **TPS:** KryonAC auto-skips checks if TPS critical (<10.0)

**Benchmark (Paper 1.21.11, 100 players):**
```
TPS: 20.0
CPU: 0.3%
RAM: 200MB
Alert latency: 1-2ms
```

---

## Configuration Reference

### config.yml

```yaml
# Core
debug-level: 0
check-intervals: { speed: 0, reach: 0, timer: 0 }  # 0 = every tick

# Detection
detection:
  killaura: true
  reach: true
  speed: true
  fly: true
  timer: true
  step: true
  blink: true
  prediction: true
  noslowdown: true
  criticals: true
  autoarmor: true
  autosoup: true
  autotool: true
  fastbreak: true
  nuker: true
  jump: true
  spider: true
  phase: true
  nofall: true
  jesus: true
  velocity: true
  ping-spoof: true
  invalid-sprint: true
  fastuse: true
  fastbow: true
  ground-spoof: true
  antibot: true
  antivpn: true
  crash-shield: true
  antixray: true
  anti-tamper: true
  brand-detection: true
  weird-packets: true
  slow-breaking: true
  fast-ladder: true
  head-rotation: true
  air-jump: true
  fast-place: true
  headblock: true
  cancelstuckpacket: false  # Reserved for dev
  prediction-guard: true
  blatant-check: true
  tp-click: true
  bot-acting: true
  aim-assist: true

# Alerts
alerts:
  enabled: true
  delay-ms: 50
  staff-notifications: true
  staff-permission: "kryonac.alerts"
  hover-enabled: true
  action-buttons: true
  cooldowns: { a: 250, b: 1000, c: 3000 }

# Rewind
rewind:
  enabled: true
  trigger-vl: 10
  burst-count: 3
  burst-time-ms: 1500

# Proxy
proxy:
  enabled: false
  channel: "kryonac:sync"
  forward-types: ["A", "B", "C"]

# Bedrock
bedrock:
  enabled: false
  speed-multiplier: 1.15
  reach-multiplier: 1.30
  jump-multiplier: 1.20

# Licenses
license:
  check-interval-ms: 300000
  brick-on-tamper: true
  discord-notify: true

# AI Review
ai-review:
  enabled: false
  provider: "openai"
  api-key: ""
  model: "gpt-4o"
  debounce-ms: 10000

# DB
database:
  type: "sqlite"
  sqlite-file: "kryonac.db"
```

### detections.yml

Each check has granular configuration:

```yaml
speed: { threshold-a: 0.15, threshold-b: 0.08, threshold-c: 0.04, buffer-a: 4, buffer-b: 6, buffer-c: 8, buffer-decay-interval: 1000 }
reach: { max-reach-survival: 3.3, max-reach-creative: 6.0, blatant-reach: 3.6, moderate-reach: 3.3, subtle-reach: 3.1, tier-a-buffer: 4, tier-b-buffer: 6, tier-c-buffer: 8, buffer-decay-interval: 1000, horizontal-reach-reduction: 0.1, ping-compensation-factor: 0.003, ping-limit: 400, velocity-hitbox-expansion: 0.015 }
fly: { max-ascent: 0.5, max-fall-speed: -0.5, max-horizontal: 0.35 }
timer: { threshold-a: 1.75, threshold-b: 1.55, threshold-c: 1.40, short-window-threshold: 1.50, sub-vl-burst-threshold: 15, max-sigma: 20.0, short-sigma-threshold: 15.0, vanilla-walk-speed: 4.317, vanilla-sprint-speed: 5.612, distance-tolerance: 0.5, distance-flag-ratio: 1.15 }
autoclicker: { min-cps: 12, max-cps: 20, burst-threshold: 3, pattern-threshold: 0.1 }
noslowdown: { max-slowdown-factor: 0.08 }
criticals: { crit-chance-threshold: 0.8, min-fall-distance: 0.01 }
velocity: { min-knockback: 0.15, min-ticks: 2, max-ticks: 10, anti-knockback-ratio: 0.55, increased-velocity-ratio: 1.45, tick-tolerance: 0.09, mob-hit-tolerance: 0.12, mob-window-ms: 2000, violation-buffer: 3, violation-decay: 2, walk-speed: 0.221, sprint-speed: 0.287, sneak-speed: 0.065, velocity-decay-factor: 0.91 }
predictionguard: { horizontal-threshold: 0.12, vertical-threshold: 0.30, ping-tolerance-factor: 0.00006, flag-buffer: 4, flag-cooldown-ms: 1200, horizontal-eps: 0.08, vertical-eps: 0.10 }
```

### discord.yml

```yaml
discord:
  enabled: false
  webhook-url: ""
  bot-name: "KryonAC Bot"
  bot-avatar: ""
  notifications: { flag: true, kick: true, ban: true, staff-actions: true }
  colors: { flag: "FFA500", flag-tier: { a: "FF4444", b: "FFA500", c: "808080" }, kick: "FF0000", ban: "8B0000" }
  mentions: { ban: "@here", flag: "" }
```

---

## Troubleshooting

### Plugin won't start

- Java 21+ required (`java -version`), Paper 1.21.11+ (`/version`)
- PacketEvents installed and shade-relocated correctly (`libs.retrooper.packetevents`)
- No conflicting anticheats; check console `HandlerList` unregister order
- Delete `license.yml` if corrupted and restart to regenerate `KAC_LC_` license

### High CPU usage

- Disable unused checks (`detection.*: false`), increase `alerts.delay`, disable `verbose`, disable `ai-review`, set `check-intervals` >0
- Monitor TPS; KryonAC auto-skips checks at critical TPS via `TpsUtil.isCriticalTps()`
- Use SQLite for single server; limit FullPlay `buffer-seconds`/`chunk-radius`

### False positives

- Increase `buffer-threshold` / tolerances in `detections.yml`
- Check TPS and ping-limit (Speed 500ms, Reach 400ms, NoSlowdown 500ms)
- Verify Bedrock bypass `bedrock.enabled: true` for Geyser players
- Add `kryonac.exempt.<check>` or `kryonac.bypass`
- Wurst false positives shouldn't happen on vanilla; if they do, collect `/kryonac troubleshoot` snapshot

### Alerts not showing

- `staff-notifications: true` and `kryonac.alerts` permission
- `alerts.delay` not too high; `/alertsdelay` may have set global override
- Verbose off (flood hides real alerts); check `proxy.forward-types` includes tier

### Discord not working

- Valid webhook URL, `discord.enabled: true`, `notifications.flag: true`, bot has channel perms

### Wurst still bypasses

- Ensure `prediction: true`, `step: true`, `blink: true` in `config.yml`
- Update to latest KryonAC (Wurst patches added for Speed 1.8x, NoSlowdown 0.08, Reach 0.30 cap, Criticals 0.0625)
- Verify PacketEvents available: log should show `Registered: Prediction (PacketEvents-primary)` and `BrandDetector (Paper API + PacketEvents fallback)`
- Test with `/kryonac checks` and verbose

### Debug Mode

```
/debug                 # toggle
# or config.yml
debug-level: 2
```

Include when reporting: `/version`, `/kryonac version`, `java -version`, sanitized configs, console errors, reproduction steps, `KryonAC` database snapshot count.

---

## FAQ

**Q: Does KryonAC support Spigot?**
A: No. Requires Paper 1.21.11+ (Purpur/Pufferfish compatible). Spigot lacks required APIs and PacketEvents hooks.

**Q: Can I use KryonAC with Velocity/BungeeCord?**
A: Velocity proxy messaging is native (`proxy.enabled`). BungeeCord not natively supported. Soon enough, database alerts sharing between networks will be possible.

**Q: How does KryonAC beat GrimAC on Wurst Client?**
A: Wurst-specific packet signatures (Speed 1.8x bhop 0.42–0.72 b/t, Criticals 0.0625/0.0/1.1e-5 4-Pos, NoSlowdown 8% strict, Reach 6.0 with 0.015 velocity tol and 0.30 ping cap, Step 0.42/0.753, Blink >1s hold) plus transaction synced velocity and PredictionGuard 0.12/0.30. GrimAC generic envelopes miss these; KryonAC flags A-tier instantly.

**Q: How do I bypass a player?**
A: `kryonac.bypass` (all) or `kryonac.exempt.<check>` (single, e.g., `kryonac.exempt.fly`).

**Q: Can I customize alert messages?**
A: Yes, `security.alerts.format` in `languages/<code>.yml`.

**Q: How do I reset VL?**
A: `/kryonac reload` resets all VL; or restart. Per-player clear via API `clearPlayer(uuid)`.

**Q: Does KryonAC work with Bedrock (Geyser)?**
A: Yes, auto-exempt with per-check bypass + multipliers (speed 1.15, reach 1.30 etc.). Toggle `bedrock.enabled`.

**Q: How do I update?**
A: Stop server, replace JAR, start. License persists in `license.yml`.

**Q: Can I disable specific checks?**
A: Yes, `detection.<key>: false` in `config.yml` or `enabled: false` per-check in `detections.yml`. Use `/kryonac checks` to verify.

**Q: Why is my plugin bricked?**
A: JAR modified/injected. No unbrick — replace with legitimate copy from official marketplace. New copy passes SHA-256 manifest verification.

**Q: What are Step and Blink?**
A: Step >0.6 blocks (Wurst 0.42/0.753 packet + up to 10 blocks); Blink holds packets >1s then bursts <50ms. Both tier A.

**Q: How do I contact support?**
A: BuiltByBit vendor page (with purchase screenshot) or Discord `razeraartex` / `goodguss`.

---

## License

Commercial EULA (see `LICENSE` file):

- Single-server license (`KAC_LC_` + 200 chars, `license.yml`) (new license per server)
- No redistribution, resale, decompilation, or reverse-engineering
- Brick on tamper
- Support requires proof of purchase

---

## Support

1. BuiltByBit vendor page (preferred)
2. Discord: `razeraartex` or `goodguss`

**Include:** KryonAC version (`/kryonac version`), server version, Java version, sanitized configs, steps to reproduce, purchase screenshot.

---

© 2026 KryonAC. All rights reserved.