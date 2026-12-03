# KryonAC AntiCheat

**The modern anticheat for Minecraft Paper 1.21.11** — packet-first detection that actually catches Wurst.

---

## What is this?

KryonAC is an anticheat plugin built to stop cheaters on your server. It analyzes packets in real-time, simulates physics to spot impossible movement, and uses machine learning to verify suspicious behavior. It's fast, accurate, and doesn't spam you with false positives.

**TL;DR:** Better than GrimAC on Wurst, cleaner alerts, built-in staff tools.

---

## Requirements

- **Java 21+**
- **Paper 1.21.11+** (Purpur/Pufferfish okay, Spigot won't work)

---

## Installation

1. Download from BuiltByBit
2. Drop the JAR into `plugins/`
3. Restart server
4. Configure `config.yml` if you want to tweak stuff

---

## Key Features

### Detection
- **43 checks** for combat, movement, blocks, packets
- **Packet-first** scanning via PacketEvents
- **Wurst signatures** for Speed, Reach, Step, Blink, Criticals
- **Rewind** system—flag a cheater and they teleport back 0.5s

### Staff Tools
- `/kryonac ss <player>` – Screenshare and inspect inventory
- `/kryonac spec <player>` – Spectate mode
- `/kryonac freeze <player>` – Freeze player
- `/fullplay <player>` – 3D replay viewer
- `/staffchat` – Cross-server staff chat (Velocity)

### Alerts
- Tier A (critical), B (suspicious), C (watch)
- Discord webhook integration
- `/verbose` mode for debugging
- Action buttons (SS, Freeze, Ban, Logs, Follow)

### Protection
- AntiXray (ore obfuscation)
- AntiBot (Glacier queue)
- Anti-tamper (SHA-256 JAR verification)
- AntiVPN

### AI Review
- Auto-analyze flags with Gemini, OpenAI, Groq, etc.
- Async—zero performance hit
- Conclusions: CHEAT / LEGIT / FALSE_ALERT

---

## Configuration

### Quick Start

**config.yml** — enable/disable checks, set alert delays, configure Bedrock/Proxy:
```yaml
detection:
  killaura: true
  reach: true
  speed: true
  fly: true
  # ...35 more checks

alerts:
  enabled: true
  cooldowns: { a: 250, b: 1000, c: 3000 }

discord:
  enabled: true
  webhook-url: "https://discord.com/api/webhooks/..."
```

**detections.yml** — fine-tune thresholds per check (ping-limit, reach-max, speed-threshold, etc.)

**database.yml** — SQLite (default) or MySQL/PostgreSQL

---

## Commands

| Command | What it does |
|---------|------------|
| `/kryonac` | Plugin info |
| `/kryonac ss <player>` | Screenshare player |
| `/kryonac spec <player>` | Spectate player |
| `/kryonac freeze <player>` | Freeze player |
| `/kryonac history <player>` | View alert history |
| `/kryonac checks` | List enabled checks |
| `/kryonac reload` | Reload config |
| `/verbose` | Debug mode (shows all alerts) |
| `/inv <player>` | View inventory |
| `/staffchat <msg>` | Staff chat |

---

## Permissions

```yaml
kryonac.admin           # All commands
kryonac.alerts          # Receive alerts
kryonac.bypass          # Bypass all checks
kryonac.exempt.<check>  # Bypass single check (e.g., kryonac.exempt.fly)
kryonac.staff           # Staff tools (SS, Spec, Freeze)
```

---

## Performance

- **<0.5% tick overhead** on average server
- **~150MB base memory** + 50MB per 100 players
- **1-2ms alert latency**
- Auto-skips checks if TPS drops critical

---

## How it beats GrimAC on Wurst

- Wurst-specific packet signatures (Speed 1.8x bhop, Criticals 0.0625, NoSlowdown 8%, Reach 6.0)
- Stricter velocity tolerance (0.015)
- Ping cap at 0.30 (not 1.48)
- Blink detection for >1s packet hold
- Flags in **1-3 ticks** vs GrimAC's 3-6

---

## Proxy & Bedrock

- **Velocity:** Built-in support (`proxy.enabled: true`)
- **BungeeCord:** Coming soon (v4.1)
- **Bedrock/Geyser:** Auto-exempt with tolerance multipliers

---

## Database

SQLite by default (stored in `kryonac.db`). Stores:
- Alert history
- Ban/kick logs
- Replay footage
- License data

Switch to MySQL/PostgreSQL in `database.yml` if you want.

---

## Troubleshooting

**Plugin won't start?**
- Check Java 21+ and Paper 1.21.11+
- Verify PacketEvents installed
- Delete `license.yml` and restart if corrupted

**High CPU?**
- Disable unused checks in `config.yml`
- Increase `alerts.delay-ms`
- Disable `ai-review` if not using

**False positives?**
- Increase tolerances in `detections.yml`
- Check server TPS (lag causes flags)
- Enable Bedrock bypass if using Geyser

**Alerts not showing?**
- Verify staff have `kryonac.alerts` permission
- Check `/alertsdelay` isn't set too high
- Turn off `/verbose` if it's spamming

**Discord not working?**
- Valid webhook URL?
- `discord.enabled: true` in config?
- Bot has channel permissions?

---

## Wurst Bypass Help

If Wurst still bypasses:
1. Ensure `prediction: true`, `step: true`, `blink: true` in config
2. Update to latest KryonAC build
3. Check `/kryonac checks` shows all enabled
4. Use `/verbose` and `/kryonac troubleshoot` to debug
5. Discord: `razeraartex` or `goodguss`

---

## Support

1. **BuiltByBit vendor page** (with purchase screenshot)
2. **Discord:** `razeraartex` or `goodguss`

Include: `/version`, `/kryonac version`, Java version, `config.yml` (sanitized), reproduction steps.

---

## Price

**€13.99** one-time on BuiltByBit — lifetime updates included.

---

## License

Single-server license. No redistribution, resale, or modification. Brick on tamper.

---

© 2026 KryonAC. All rights reserved.