package com.kryonac.kryonAC.managers;

import com.kryonac.kryonAC.KryonAC;
import com.kryonac.kryonAC.utils.MessageUtil;
import com.kryonac.kryonAC.utils.KryonLogger;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class AiReviewManager {

    private final KryonAC plugin;
    private final HttpClient httpClient;

    private boolean enabled;
    private String provider;
    private String apiKey;
    private String geminiModel;
    private String openaiBaseUrl;
    private String openaiModel;
    private String anthropicModel;
    private String anthropicApiVersion;
    private int debounceSeconds;
    private boolean discordEnabled;
    private boolean storeResults;
    private String thinkingLevel;

    private final Map<UUID, DebounceState> debounceMap = new ConcurrentHashMap<>();
    private final Queue<AiRequest> requestQueue = new ConcurrentLinkedQueue<>();
    private volatile boolean queueProcessing = false;
    private int activeRequests = 0;
    private static final int MAX_CONCURRENT = 3;
    private static final int QUEUE_MAX_SIZE = 50;

    private final org.bukkit.scheduler.BukkitTask debounceTask;

    public AiReviewManager(KryonAC plugin) {
        this.plugin = plugin;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        reload();
        this.debounceTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickDebounce, 20L, 20L);
    }

    public void reload() {
        var cfg = plugin.getConfig();
        this.enabled = cfg.getBoolean("ai-review.enabled", false);
        this.provider = cfg.getString("ai-review.provider", "gemini");
        this.apiKey = cfg.getString("ai-review.api-key", "");
        this.geminiModel = cfg.getString("ai-review.model", "gemini-2.0-flash-lite");
        this.openaiBaseUrl = cfg.getString("ai-review.openai.base-url", "https://api.openai.com/v1");
        this.openaiModel = cfg.getString("ai-review.openai.model", "gpt-4o-mini");
        this.anthropicModel = cfg.getString("ai-review.anthropic.model", "claude-sonnet-4-20250514");
        this.anthropicApiVersion = cfg.getString("ai-review.anthropic.api-version", "2023-06-01");
        this.thinkingLevel = cfg.getString("ai-review.thinking-level", "medium");
        this.debounceSeconds = cfg.getInt("ai-review.debounce-seconds", 10);
        this.discordEnabled = cfg.getBoolean("ai-review.discord", false);

        File dbFile = new File(plugin.getDataFolder(), "database.yml");
        YamlConfiguration dbCfg = YamlConfiguration.loadConfiguration(dbFile);
        if (dbCfg == null) dbCfg = new YamlConfiguration();
        this.storeResults = dbCfg.getBoolean("ai-review.store-results", true);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isEmpty();
    }

    public String getProvider() {
        return provider;
    }

    /**
     * Returns which AIs are supported by this provider.
     */
    public static List<String> getSupportedProviders() {
        return Arrays.asList("gemini", "openai", "anthropic");
    }

    /**
     * Returns example AI services for the "openai" provider.
     */
    public static List<String> getOpenAiCompatibleServices() {
        return Arrays.asList(
                "OpenAI (api.openai.com)",
                "DeepSeek (api.deepseek.com)",
                "OpenRouter (openrouter.ai/api/v1)",
                "Together AI (api.together.xyz/v1)",
                "Groq (api.groq.com/openai/v1)",
                "Mistral (api.mistral.ai/v1)",
                "Any OpenAI-compatible API"
        );
    }

    public void onFlag(Player target, String checkName, String type, String checkKind, String info, double vl) {
        if (!enabled || !hasApiKey()) return;

        String blockBelow = "unknown";
        String blockAt = "unknown";
        boolean onGround = target.isOnGround();
        String gameMode = target.getGameMode().name();
        String surroundingBlocks = "unknown";
        String causeBlock = "unknown";
        try {
            org.bukkit.Location loc = target.getLocation();
            blockBelow = loc.getBlock().getRelative(org.bukkit.block.BlockFace.DOWN).getType().name();
            blockAt = loc.getBlock().getType().name();

            // Scan 3x3x3 around player for surrounding block context
            StringBuilder sb = new StringBuilder();
            for (int dy = -1; dy <= 2; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        String matName = loc.getBlock().getRelative(dx, dy, dz).getType().name();
                        if (!matName.equals("AIR") && !matName.equals("CAVE_AIR") && !matName.equals("VOID_AIR")) {
                            if (sb.length() > 0) sb.append(", ");
                            sb.append("(").append(dx).append(",").append(dy).append(",").append(dz).append(")=").append(matName);
                        }
                    }
                }
            }
            if (sb.length() > 0) surroundingBlocks = sb.toString();

            // Identify which block likely caused the flag based on check type
            causeBlock = identifyCauseBlock(target, checkName, info);
        } catch (Exception e) { KryonLogger.staticWarn("AiReviewManager", "Error: " + e.getMessage()); }

        UUID uuid = target.getUniqueId();
        DebounceState state = debounceMap.computeIfAbsent(uuid, k -> new DebounceState());
        state.playerUuid = uuid;
        state.playerName = target.getName();
        state.world = target.getWorld().getName();
        state.ping = target.getPing();
        state.flags.add(new FlagData(checkName, type, checkKind, info, vl, System.currentTimeMillis(),
                blockBelow, blockAt, onGround, gameMode, surroundingBlocks, causeBlock));
        state.lastFlagTime = System.currentTimeMillis();
    }

    private String identifyCauseBlock(Player target, String checkName, String info) {
        try {
            org.bukkit.Location loc = target.getLocation();
            // For Phase: find the solid block the player is near/inside
            if (checkName.contains("Phase")) {
                for (int dy = -1; dy <= 2; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            org.bukkit.block.Block b = loc.getBlock().getRelative(dx, dy, dz);
                            String matName = b.getType().name();
                            if (!matName.equals("AIR") && !matName.equals("CAVE_AIR")
                                    && !matName.equals("VOID_AIR") && !matName.equals("WATER")
                                    && !matName.equals("LAVA")) {
                                if (matName.endsWith("_STAIRS") || matName.endsWith("_SLAB")
                                        || matName.endsWith("_FENCE") || matName.endsWith("_WALL")
                                        || matName.endsWith("_CARPET") || matName.contains("END_ROD")
                                        || matName.contains("CHAIN") || matName.contains("LIGHTNING_ROD")) {
                                    return matName + " at (" + dx + "," + dy + "," + dz + ")";
                                }
                            }
                        }
                    }
                }
                // Fallback: return the first non-air block near feet
                org.bukkit.block.Block belowFeet = loc.getBlock().getRelative(org.bukkit.block.BlockFace.DOWN);
                return belowFeet.getType().name() + " (below feet)";
            }
            // For AirJump/Speed/Timer: block below feet
            if (checkName.contains("AirJump") || checkName.contains("Speed") || checkName.contains("Timer")) {
                return loc.getBlock().getRelative(org.bukkit.block.BlockFace.DOWN).getType().name();
            }
        } catch (Exception e) { KryonLogger.staticWarn("AiReviewManager", "Error: " + e.getMessage()); }
        return "unknown";
    }

    private void tickDebounce() {
        long now = System.currentTimeMillis();
        long cutoff = now - TimeUnit.SECONDS.toMillis(debounceSeconds);

        for (Iterator<Map.Entry<UUID, DebounceState>> it = debounceMap.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, DebounceState> entry = it.next();
            DebounceState state = entry.getValue();

            if (state.flags.isEmpty()) {
                it.remove();
                continue;
            }

            if (state.lastFlagTime < cutoff && !state.submitted) {
                state.submitted = true;
                enqueueRequest(state);
                it.remove();
            }
        }
    }

    private void enqueueRequest(DebounceState state) {
        if (requestQueue.size() >= QUEUE_MAX_SIZE) {
            plugin.getLogger().warning("[KryonAC-AI] Queue full (" + QUEUE_MAX_SIZE + "), dropping batch for " + state.playerName);
            return;
        }
        requestQueue.add(new AiRequest(
                state.playerUuid,
                state.playerName,
                state.world,
                state.ping,
                new ArrayList<>(state.flags)
        ));
        processQueue();
    }

    private void processQueue() {
        if (queueProcessing || activeRequests >= MAX_CONCURRENT) return;
        AiRequest request = requestQueue.poll();
        if (request == null) return;

        queueProcessing = true;
        activeRequests++;

        Player target = Bukkit.getPlayer(request.playerUuid);
        if (target == null) {
            activeRequests--;
            queueProcessing = false;
            processQueue();
            return;
        }

        submitToAI(target, request);
    }

    // ── Provider routing ──

    private void submitToAI(Player target, AiRequest request) {
        switch (provider.toLowerCase()) {
            case "openai" -> submitToOpenAI(target, request);
            case "anthropic" -> submitToAnthropic(target, request);
            default -> submitToGemini(target, request);
        }
    }

    // ── Gemini provider ──

    private void submitToGemini(Player target, AiRequest request) {
        String language = resolveLanguage();
        String prompt = buildPrompt(target, request, language);

        String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                + geminiModel + ":generateContent";

        String jsonBody = "{\"contents\":[{\"parts\":[{\"text\":\"" + escapeJson(prompt) + "\"}]}],"
                + "\"generationConfig\":{\"temperature\":0.2,\"maxOutputTokens\":2048}}";

        HttpRequest httpReq = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        httpClient.sendAsync(httpReq, HttpResponse.BodyHandlers.ofString())
                .orTimeout(30, TimeUnit.SECONDS)
                .thenAccept(response -> handleGeminiResponse(target, request, response))
                .exceptionally(ex -> {
                    handleError(target, request, ex);
                    return null;
                });
    }

    private void handleGeminiResponse(Player target, AiRequest request, HttpResponse<String> response) {
        int status = response.statusCode();
        String body = response.body();

        if (status == 429) {
            requeue(request);
            return;
        }

        if (status != 200 || body == null) {
            plugin.getLogger().warning("[KryonAC-AI] Gemini error " + status + " for " + request.playerName + ": " + truncate(body, 200));
            finishProcessing();
            return;
        }

        // Extract text from Gemini envelope: candidates[0].content.parts[0].text
        String innerText = extractGeminiText(body);
        if (innerText == null) {
            plugin.getLogger().warning("[KryonAC-AI] Failed to extract Gemini response text for " + request.playerName);
            finishProcessing();
            return;
        }

        AiResult result = parseResultJson(innerText);
        if (result == null) {
            plugin.getLogger().warning("[KryonAC-AI] Failed to parse AI response for " + request.playerName + ": " + truncate(innerText, 300));
            finishProcessing();
            return;
        }

        finishRequest(target, request, result, geminiModel);
    }

    private String extractGeminiText(String body) {
        try {
            int start = body.indexOf('{');
            int end = body.lastIndexOf('}');
            if (start == -1 || end == -1) return null;

            // Navigate to candidates[0].content.parts[0].text
            String outer = body.substring(start, end + 1);
            String searchCandidates = "\"candidates\"";
            int ci = outer.indexOf(searchCandidates);
            if (ci == -1) return null;

            String searchText = "\"text\"";
            int ti = outer.indexOf(searchText, ci);
            if (ti == -1) return null;

            int colon = outer.indexOf(':', ti + searchText.length());
            if (colon == -1) return null;
            int qStart = outer.indexOf('"', colon + 1);
            if (qStart == -1) return null;

            StringBuilder sb = new StringBuilder();
            boolean escaped = false;
            for (int i = qStart + 1; i < outer.length(); i++) {
                char c = outer.charAt(i);
                if (escaped) {
                    sb.append(c);
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    break;
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC-AI] Gemini text extraction error: " + e.getMessage());
            return null;
        }
    }

    // ── OpenAI-compatible provider ──

    private void submitToOpenAI(Player target, AiRequest request) {
        String language = resolveLanguage();
        String prompt = buildPrompt(target, request, language);

        String url = openaiBaseUrl.replaceAll("/+$", "") + "/chat/completions";

        String jsonBody = "{\"model\":\"" + escapeJson(openaiModel) + "\","
                + "\"messages\":[{\"role\":\"user\",\"content\":\"" + escapeJson(prompt) + "\"}],"
                + "\"temperature\":0.2,"
                + "\"max_tokens\":2048}";

        HttpRequest httpReq = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        httpClient.sendAsync(httpReq, HttpResponse.BodyHandlers.ofString())
                .orTimeout(30, TimeUnit.SECONDS)
                .thenAccept(response -> handleOpenAiResponse(target, request, response))
                .exceptionally(ex -> {
                    handleError(target, request, ex);
                    return null;
                });
    }

    private void handleOpenAiResponse(Player target, AiRequest request, HttpResponse<String> response) {
        int status = response.statusCode();
        String body = response.body();

        if (status == 429) {
            requeue(request);
            return;
        }

        if (body == null) {
            plugin.getLogger().warning("[KryonAC-AI] OpenAI empty response for " + request.playerName);
            finishProcessing();
            return;
        }

        // Check for API error object (OpenAI returns 200 with error in body sometimes)
        if (body.contains("\"error\"")) {
            String errMsg = extractOpenAiError(body);
            if (errMsg != null) {
                plugin.getLogger().warning("[KryonAC-AI] OpenAI error for " + request.playerName + ": " + errMsg);
            }
            if (status != 200) {
                finishProcessing();
                return;
            }
        }

        // Extract text from OpenAI envelope: choices[0].message.content
        String innerText = extractOpenAiText(body);
        if (innerText == null) {
            plugin.getLogger().warning("[KryonAC-AI] Failed to extract OpenAI response text for " + request.playerName);
            finishProcessing();
            return;
        }

        AiResult result = parseResultJson(innerText);
        if (result == null) {
            plugin.getLogger().warning("[KryonAC-AI] Failed to parse AI response for " + request.playerName + ": " + truncate(innerText, 300));
            finishProcessing();
            return;
        }

        finishRequest(target, request, result, openaiModel);
    }

    private String extractOpenAiText(String body) {
        try {
            // Parse choices[0].message.content
            String searchChoices = "\"choices\"";
            int ci = body.indexOf(searchChoices);
            if (ci == -1) return null;

            String searchContent = "\"content\"";
            int conti = body.indexOf(searchContent, ci);
            if (conti == -1) return null;

            int colon = body.indexOf(':', conti + searchContent.length());
            if (colon == -1) return null;
            int qStart = body.indexOf('"', colon + 1);
            if (qStart == -1) return null;

            StringBuilder sb = new StringBuilder();
            boolean escaped = false;
            for (int i = qStart + 1; i < body.length(); i++) {
                char c = body.charAt(i);
                if (escaped) {
                    sb.append(c);
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    break;
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC-AI] OpenAI text extraction error: " + e.getMessage());
            return null;
        }
    }

    private String extractOpenAiError(String body) {
        try {
            String searchMsg = "\"message\"";
            int mi = body.indexOf(searchMsg);
            if (mi == -1) return null;
            int colon = body.indexOf(':', mi + searchMsg.length());
            if (colon == -1) return null;
            int qStart = body.indexOf('"', colon + 1);
            if (qStart == -1) return null;

            StringBuilder sb = new StringBuilder();
            boolean escaped = false;
            for (int i = qStart + 1; i < body.length(); i++) {
                char c = body.charAt(i);
                if (escaped) {
                    sb.append(c);
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    break;
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    // ── Anthropic / Claude provider ──

    private void submitToAnthropic(Player target, AiRequest request) {
        String language = resolveLanguage();
        String prompt = buildPrompt(target, request, language);

        String url = "https://api.anthropic.com/v1/messages";

        String jsonBody = "{\"model\":\"" + escapeJson(anthropicModel) + "\","
                + "\"max_tokens\":2048,"
                + "\"messages\":[{\"role\":\"user\",\"content\":\"" + escapeJson(prompt) + "\"}]}";

        HttpRequest httpReq = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Content-Type", "application/json")
                .header("x-api-key", apiKey)
                .header("anthropic-version", anthropicApiVersion)
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        httpClient.sendAsync(httpReq, HttpResponse.BodyHandlers.ofString())
                .orTimeout(30, TimeUnit.SECONDS)
                .thenAccept(response -> handleAnthropicResponse(target, request, response))
                .exceptionally(ex -> {
                    handleError(target, request, ex);
                    return null;
                });
    }

    private void handleAnthropicResponse(Player target, AiRequest request, HttpResponse<String> response) {
        int status = response.statusCode();
        String body = response.body();

        if (status == 429) {
            requeue(request);
            return;
        }

        if (body == null) {
            plugin.getLogger().warning("[KryonAC-AI] Anthropic empty response for " + request.playerName);
            finishProcessing();
            return;
        }

        if (body.contains("\"error\"")) {
            String errMsg = extractAnthropicError(body);
            plugin.getLogger().warning("[KryonAC-AI] Anthropic error for " + request.playerName + ": " + (errMsg != null ? errMsg : truncate(body, 200)));
            if (status != 200) {
                finishProcessing();
                return;
            }
        }

        // Extract text from Anthropic response: content[0].text
        String innerText = extractAnthropicText(body);
        if (innerText == null) {
            plugin.getLogger().warning("[KryonAC-AI] Failed to extract Anthropic response text for " + request.playerName);
            finishProcessing();
            return;
        }

        AiResult result = parseResultJson(innerText);
        if (result == null) {
            plugin.getLogger().warning("[KryonAC-AI] Failed to parse AI response for " + request.playerName + ": " + truncate(innerText, 300));
            finishProcessing();
            return;
        }

        finishRequest(target, request, result, anthropicModel);
    }

    private String extractAnthropicText(String body) {
        try {
            String searchContent = "\"content\"";
            int ci = body.indexOf(searchContent);
            if (ci == -1) return null;

            String searchText = "\"text\"";
            int ti = body.indexOf(searchText, ci);
            if (ti == -1) return null;

            int colon = body.indexOf(':', ti + searchText.length());
            if (colon == -1) return null;
            int qStart = body.indexOf('"', colon + 1);
            if (qStart == -1) return null;

            StringBuilder sb = new StringBuilder();
            boolean escaped = false;
            for (int i = qStart + 1; i < body.length(); i++) {
                char c = body.charAt(i);
                if (escaped) {
                    sb.append(c);
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    break;
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC-AI] Anthropic text extraction error: " + e.getMessage());
            return null;
        }
    }

    private String extractAnthropicError(String body) {
        try {
            String searchMsg = "\"message\"";
            int mi = body.indexOf(searchMsg);
            if (mi == -1) return null;
            int colon = body.indexOf(':', mi + searchMsg.length());
            if (colon == -1) return null;
            int qStart = body.indexOf('"', colon + 1);
            if (qStart == -1) return null;
            StringBuilder sb = new StringBuilder();
            boolean escaped = false;
            for (int i = qStart + 1; i < body.length(); i++) {
                char c = body.charAt(i);
                if (escaped) { sb.append(c); escaped = false; }
                else if (c == '\\') { escaped = true; }
                else if (c == '"') { break; }
                else { sb.append(c); }
            }
            return sb.toString();
        } catch (Exception e) { return null; }
    }

    // ── Shared: language, prompt, JSON parsing, result handling ──

    private String resolveLanguage() {
        String lang = plugin.getConfig().getString("language", "en");
        Map<String, String> langNames = new LinkedHashMap<>();
        langNames.put("en", "English");
        langNames.put("it", "Italian");
        langNames.put("es", "Spanish");
        langNames.put("fr", "French");
        langNames.put("de", "German");
        langNames.put("pt", "Portuguese");
        langNames.put("ru", "Russian");
        langNames.put("ja", "Japanese");
        langNames.put("zh", "Chinese");
        langNames.put("ar", "Arabic");
        langNames.put("et", "Estonian");
        langNames.put("in", "Hindi");
        return langNames.getOrDefault(lang, "English");
    }

    private String buildPrompt(Player target, AiRequest request, String language) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are a Minecraft anticheat expert reviewing flagged players.\n");
        sb.append("Your job: determine if the player is cheating or legitimate based on the evidence.\n");
        sb.append("Be fair and balanced — don't assume anything. Judge based on the DATA.\n\n");

        sb.append("KNOWN FALSE POSITIVE RULES:\n");
        sb.append("- Walking near partial blocks (slabs, stairs, trapdoors, fences, walls, carpets, end rods) → Phase is FALSE.\n");
        sb.append("- Jumping off steps/slabs/trapdoors → AirJump/Jump are FALSE.\n");
        sb.append("- Timer with high σ (>20) → likely lag, not cheat.\n");
        sb.append("- Single check type with no pattern → likely LEGIT.\n");
        sb.append("- Only flag near partial blocks → LEGIT.\n\n");

        sb.append("REAL CHEAT PATTERNS (strong evidence of cheating):\n");
        sb.append("- Speed + Timer firing TOGETHER = player is moving too fast AND sending extra packets = CHEAT.\n");
        sb.append("- Speed + AirJump + Jump = flying/hovering = CHEAT.\n");
        sb.append("- KillAura + Reach + Velocity = combat cheating = CHEAT.\n");
        sb.append("- Multiple DIFFERENT check types with high VL = CHEAT.\n");
        sb.append("- Speed above 0.30 blocks/tick sustained = CHEAT.\n");
        sb.append("- Timer ratio > 1.2x with LOW σ = consistent speed hack = CHEAT.\n\n");

        sb.append("When to say LEGIT (false positive patterns):\n");
        sb.append("- ALL alerts are near partial blocks (slabs/stairs/trapdoors/fences).\n");
        sb.append("- Timer has high σ (>20) = lag/jitter.\n");
        sb.append("- Only 1 check type fires occasionally with low VL.\n");
        sb.append("- AirJump happens exactly when leaving ground (normal jump).\n");
        sb.append("- Phase near fences/walls/end rods.\n\n");

        sb.append("=== PLAYER DATA ===\n");
        sb.append("Ping: ").append(request.ping).append("ms\n");
        sb.append("World: ").append(request.world).append("\n\n");

        sb.append("=== DETECTION FLAGS ===\n");
        for (FlagData fd : request.flags) {
            sb.append("- Check: ").append(fd.checkName)
                    .append(" | Severity: ").append(fd.type)
                    .append(" | VL: ").append(String.format("%.1f", fd.vl))
                    .append("\n  Info: ").append(fd.info)
                    .append("\n  Block below: ").append(fd.blockBelow)
                    .append(" | Block at feet: ").append(fd.blockAt)
                    .append(" | On ground: ").append(fd.onGround)
                    .append(" | Gamemode: ").append(fd.gameMode)
                    .append("\n  CAUSE BLOCK: ").append(fd.causeBlock)
                    .append("\n  SURROUNDING (3x3x3): ").append(fd.surroundingBlocks)
                    .append("\n");
        }

        sb.append("\nAnalyze the evidence:\n");
        sb.append("1. Which check types fired? Is it ONE type or MULTIPLE different types?\n");
        sb.append("2. Are the alerts near partial blocks? (false positive)\n");
        sb.append("3. Speed + Timer together = very strong cheat evidence.\n");
        sb.append("4. Multiple high-VL flags from different checks = strong cheat evidence.\n");
        sb.append("5. Single low-VL flag = likely false positive, say LEGIT.\n\n");

        sb.append("Keep thinking to 2-3 sentences. Keep reasoning to 1 sentence.\n");
        sb.append("Respond in ").append(language).append(".\n");
        sb.append("Respond ONLY with valid JSON (no markdown, no code blocks):\n");
        sb.append("{\n");
        sb.append("  \"conclusion\": \"CHEAT|LEGIT\",\n");
        sb.append("  \"thinking\": \"your analysis\",\n");
        sb.append("  \"reasoning\": \"your final judgment\"\n");
        sb.append("}\n");
        sb.append("conclusion: CHEAT or LEGIT (English, uppercase only).");

        return sb.toString();
    }

    private AiResult parseResultJson(String text) {
        try {
            int start = text.indexOf('{');
            int end = text.lastIndexOf('}');
            if (start == -1 || end == -1 || end <= start) return null;

            String json = text.substring(start, end + 1);

            String conclusion = extractJsonString(json, "conclusion");
            String thinking = extractJsonString(json, "thinking");
            String reasoning = extractJsonString(json, "reasoning");

            if (conclusion == null) return null;
            conclusion = conclusion.toUpperCase().trim();

            if (conclusion.equals("FALSE_ALERT")) conclusion = "LEGIT";

            if (!conclusion.equals("CHEAT") && !conclusion.equals("LEGIT")) {
                plugin.getLogger().warning("[KryonAC-AI] Unknown conclusion '" + conclusion + "'");
                return null;
            }

            if (thinking == null) thinking = "";
            if (reasoning == null) reasoning = "";

            return new AiResult(conclusion, thinking, reasoning);
        } catch (Exception e) {
            plugin.getLogger().warning("[KryonAC-AI] Parse error: " + e.getMessage());
            return null;
        }
    }

    private String extractJsonString(String json, String key) {
        String search = "\"" + key + "\"";
        int idx = json.indexOf(search);
        if (idx == -1) return null;
        int colon = json.indexOf(':', idx + search.length());
        if (colon == -1) return null;

        int start = colon + 1;
        while (start < json.length() && json.charAt(start) == ' ') start++;
        if (start >= json.length()) return null;

        if (json.charAt(start) == '"') {
            StringBuilder sb = new StringBuilder();
            boolean escaped = false;
            for (int i = start + 1; i < json.length(); i++) {
                char c = json.charAt(i);
                if (escaped) {
                    sb.append(c);
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    break;
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        int end = start;
        while (end < json.length() && json.charAt(end) != ',' && json.charAt(end) != '}' && json.charAt(end) != '\n') {
            end++;
        }
        return json.substring(start, end).trim();
    }

    private void requeue(AiRequest request) {
        if (request.retryCount >= 5) {
            plugin.getLogger().warning("[KryonAC-AI] Dropping request for " + request.playerName + " after " + request.retryCount + " retries (rate limited)");
            finishProcessing();
            return;
        }
        request.retryCount++;
        long delay = Math.min(40L * (1L << (request.retryCount - 1)), 600L);
        plugin.getLogger().warning("[KryonAC-AI] Rate limited (429), requeuing " + request.playerName
                + " (retry " + request.retryCount + "/5, delay " + (delay * 50 / 1000) + "s)");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            requestQueue.add(request);
            processQueue();
        }, delay);
        finishProcessing();
    }

    private void finishRequest(Player target, AiRequest request, AiResult result, String modelUsed) {
        if (storeResults) {
            storeResult(request, result, modelUsed);
        }

        sendAiReviewToStaff(target, request, result);

        if (discordEnabled) {
            sendAiReviewToDiscord(target, request, result);
        }

        plugin.getLogger().info("[KryonAC-AI] " + request.playerName + " -> " + result.conclusion
                + " (" + request.flags.size() + " flag(s)) [" + provider + "]");
        finishProcessing();
    }

    private void storeResult(AiRequest request, AiResult result, String modelUsed) {
        DatabaseManager db = plugin.getDatabaseManager();
        if (!db.isEnabled()) return;
        db.insertAiReview(request.playerUuid, result.conclusion, result.thinking, result.reasoning,
                request.flags.size(), request.flags.stream().map(f -> f.checkName).distinct().collect(Collectors.joining(",")),
                modelUsed);
    }

    private void sendAiReviewToStaff(Player target, AiRequest request, AiResult result) {
        String header = plugin.getLanguageManager().getMessage("security.alerts.ai.review-header");
        String conclusionDisplay;
        String conclusionColor;

        switch (result.conclusion) {
            case "CHEAT":
                conclusionDisplay = plugin.getLanguageManager().getMessage("security.alerts.ai.conclusion-cheat");
                conclusionColor = "§c";
                break;
            case "LEGIT":
                conclusionDisplay = plugin.getLanguageManager().getMessage("security.alerts.ai.conclusion-legit");
                conclusionColor = "§a";
                break;
            default:
                conclusionDisplay = plugin.getLanguageManager().getMessage("security.alerts.ai.conclusion-false");
                conclusionColor = "§e";
                break;
        }

        String hoverTemplate = plugin.getLanguageManager().getMessage("security.alerts.ai.hover");
        String hoverText = hoverTemplate
                .replace("{player}", request.playerName)
                .replace("{flags_count}", String.valueOf(request.flags.size()))
                .replace("{conclusion_color}", conclusionColor)
                .replace("{conclusion}", result.conclusion)
                .replace("{thinking}", result.thinking)
                .replace("{reasoning}", result.reasoning)
                .replace("{check_kind}", request.flags.stream().map(f -> f.checkName).distinct().collect(Collectors.joining(", ")));

        String alertText = header
                .replace("{player}", request.playerName)
                .replace("{prefix}", "")
                .replace("{conclusion}", conclusionDisplay);

        TextComponent msg = new TextComponent(MessageUtil.translateHexColorCodes(alertText));
        msg.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new TextComponent[]{new TextComponent(MessageUtil.translateHexColorCodes(hoverText))}));
        msg.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/spectate " + request.playerName));

        String staffPerm = plugin.getConfig().getString("staff-permission", "kryonac.staff");
        for (UUID staffUUID : plugin.getAlertManager().getAlertsEnabled()) {
            Player staff = Bukkit.getPlayer(staffUUID);
            if (staff != null && (staff.hasPermission(staffPerm) || staff.hasPermission("kryonac.admin") || staff.hasPermission("kryonac.alerts"))) {
                staff.spigot().sendMessage(msg);
            }
        }
    }

    private void sendAiReviewToDiscord(Player target, AiRequest request, AiResult result) {
        plugin.getLogger().info("[KryonAC-AI-DISCORD] " + request.playerName + " -> " + result.conclusion);
    }

    private void handleError(Player target, AiRequest request, Throwable ex) {
        String msg = ex.getMessage();
        if (msg != null && (msg.contains("401") || msg.contains("403"))) {
            plugin.getLogger().severe("[KryonAC-AI] API key rejected for " + request.playerName + ": " + msg);
        } else if (msg != null && (msg.contains("timeout") || msg.contains("Timeout"))) {
            if (request.retryCount >= 3) {
                plugin.getLogger().warning("[KryonAC-AI] Dropping request for " + request.playerName + " after " + request.retryCount + " timeouts");
                finishProcessing();
                return;
            }
            request.retryCount++;
            plugin.getLogger().warning("[KryonAC-AI] Request timed out for " + request.playerName + " (retry " + request.retryCount + "/3), requeuing");
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                requestQueue.add(request);
                processQueue();
            }, 60L);
            finishProcessing();
            return;
        } else {
            plugin.getLogger().warning("[KryonAC-AI] Request failed for " + request.playerName + ": " + msg);
        }
        finishProcessing();
    }

    private void finishProcessing() {
        activeRequests--;
        queueProcessing = false;
        if (!requestQueue.isEmpty()) {
            processQueue();
        }
    }

    private String escapeJson(String text) {
        return text.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }

    private String truncate(String s, int max) {
        if (s == null) return "null";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    public void removePlayer(UUID uuid) {
        debounceMap.remove(uuid);
    }

    public void shutdown() {
        if (debounceTask != null) debounceTask.cancel();
        requestQueue.clear();
        debounceMap.clear();
    }

    private static class DebounceState {
        UUID playerUuid;
        String playerName;
        String world;
        int ping;
        final List<FlagData> flags = new ArrayList<>();
        long lastFlagTime;
        boolean submitted = false;
    }

    private static class FlagData {
        final String checkName;
        final String type;
        final String checkKind;
        final String info;
        final double vl;
        final long timestamp;
        final String blockBelow;
        final String blockAt;
        final boolean onGround;
        final String gameMode;
        final String surroundingBlocks;
        final String causeBlock;
        FlagData(String checkName, String type, String checkKind, String info, double vl, long timestamp,
                 String blockBelow, String blockAt, boolean onGround, String gameMode,
                 String surroundingBlocks, String causeBlock) {
            this.checkName = checkName; this.type = type; this.checkKind = checkKind;
            this.info = info; this.vl = vl; this.timestamp = timestamp;
            this.blockBelow = blockBelow; this.blockAt = blockAt;
            this.onGround = onGround; this.gameMode = gameMode;
            this.surroundingBlocks = surroundingBlocks; this.causeBlock = causeBlock;
        }
    }

    private static class AiRequest {
        final UUID playerUuid; final String playerName; final String world;
        final int ping; final List<FlagData> flags;
        int retryCount = 0;
        AiRequest(UUID playerUuid, String playerName, String world, int ping, List<FlagData> flags) {
            this.playerUuid = playerUuid; this.playerName = playerName;
            this.world = world; this.ping = ping; this.flags = flags;
        }
    }

    private static class AiResult {
        final String conclusion; final String thinking; final String reasoning;
        AiResult(String conclusion, String thinking, String reasoning) {
            this.conclusion = conclusion; this.thinking = thinking; this.reasoning = reasoning;
        }
    }
}
