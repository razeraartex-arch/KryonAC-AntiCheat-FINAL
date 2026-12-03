# Changelog

All notable changes to KryonAC will be documented in this file.

## [4.0.0] - 2026-01-11

### Added
- Bedrock/Geyser bypass system with per-check configurable bypass
- Threshold multipliers for Bedrock players (speed, jump, timer, reach, velocity)
- `BedrockBypassManager` with config-driven bypass toggles
- `ConcurrentHashMap` for thread-safe bypass configuration
- Time-based decay for PacketGuard transaction/window click counters
- Null-safe checks throughout the codebase
- Defensive TPS array access with null/empty guards
- KryonLogger lazy initialization to prevent early-class-load NPE
- Discord webhook UTC timezone formatting
- Discord mention support without curly brace wrapping
- `.gitignore` for clean repository management

### Fixed
- ScreenshareSession NPE when staffer is null
- DatabaseManager MySQL compatibility (INSERT IGNORE / REPLACE syntax)
- ReplayManager trail particle task leak (now properly cancelled)
- NetworkCommands corrupted Unicode character in broadcast message
- index.html operator precedence bug in GM name display
- index.html toast animation (transition and opacity separated)
- index.html double assignment in player visibility logic
- index.html Escape key handler (now if-else instead of dual trigger)
- KryonAC duplicate transactionPingService.stop() in onDisable
- KryonAC dead fallback in getLanguageManager()
- PluginBootstrap potential NPE on missing detection config section
- EventHub misleading log message (copy-paste error)
- LagSimulation unguarded TPS array access
- ConfigManager indentation in catch block
- CheckType British spelling "Categorises" → "Categorizes"
- ScreenshareController redundant frozenLocations.put()
- ScreenshareController action-bar timer dead code
- ScreenshareController null-check on staffer teleport
- ScreenshareGUI redundant inventory title condition
- AiReviewManager queue stall when target player is offline
- PlayerDataManager encapsulation (now returns unmodifiable map)
- MessageUtil System.out.println → plugin logger
- DiscordWebhook color parsing with NumberFormatException guard
- TpsUtil defensive TPS array copy
- ViaVersionUtil catch Throwable → Exception
- ExemptionUtils catch Throwable → Exception
- KryonacCommand deprecated scheduleSyncDelayedTask → runTaskLater
- DupeIPCommand deprecated isBanned() → getBanList()
- pom.xml duplicate shadedPattern collision
- Fully qualified names replaced with proper imports

### Changed
- Version bumped from pre-release-3.5 to 4.0.0
- KryonacCommand help messages translated from Italian to English
- XrayBehaviorDetection comments translated from Italian to English
- AiReviewManager "requeueing" spelling fix
- ConfigManager UUID parsing indentation fix
- CheckUtils null-safe string comparisons

### Removed
- Root index.html duplicate (canonical copy in src/main/resources/fullplay/)
- 11 audit/temporary text files from project root
- .compass/ legacy directory
- KryonAC field languageManager dead code
