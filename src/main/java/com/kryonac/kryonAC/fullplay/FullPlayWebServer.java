package com.kryonac.kryonAC.fullplay;

import com.kryonac.kryonAC.KryonAC;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;
import java.util.logging.Level;

public class FullPlayWebServer {

    private final KryonAC plugin;
    private final FullPlayManager manager;
    private HttpServer server;
    private int port;
    private String externalUrl;
    private String viewerHtmlCache;

    public FullPlayWebServer(KryonAC plugin, FullPlayManager manager) {
        this.plugin = plugin;
        this.manager = manager;
        this.port = plugin.getConfig().getInt("fullplay.port", 8765);
        this.externalUrl = plugin.getConfig().getString("fullplay.external-url", "");
    }

    public void start() {
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
            server.createContext("/api/data", new DataHandler());
            server.createContext("/api/tokens", new TokensHandler());
            server.createContext("/", new ViewerHandler());
            server.setExecutor(null);
            server.start();
            plugin.getLogger().info("[FullPlay] Web server started on port " + port);
            if (!externalUrl.isEmpty()) {
                plugin.getLogger().info("[FullPlay] External URL: " + externalUrl);
            } else {
                plugin.getLogger().info("[FullPlay] Access at: http://localhost:" + port);
            }
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "[FullPlay] Failed to start web server on port " + port, e);
        }
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
            plugin.getLogger().info("[FullPlay] Web server stopped.");
        }
    }

    public int getPort() { return port; }
    public String getExternalUrl() { return externalUrl; }

    public String getUrl() {
        if (!externalUrl.isEmpty()) return externalUrl;
        return "http://localhost:" + port;
    }

    private String loadViewerHtml() {
        if (viewerHtmlCache != null) return viewerHtmlCache;
        try {
            InputStream is = plugin.getResource("fullplay/index.html");
            if (is == null) return "<h1>FullPlay viewer not found</h1>";
            Scanner scanner = new Scanner(is, StandardCharsets.UTF_8.name()).useDelimiter("\\A");
            viewerHtmlCache = scanner.hasNext() ? scanner.next() : "";
            scanner.close();
            is.close();
        } catch (Exception e) {
            viewerHtmlCache = "<h1>Error loading viewer</h1>";
        }
        return viewerHtmlCache;
    }

    private void sendJson(HttpExchange exchange, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(200, bytes.length);
        OutputStream os = exchange.getResponseBody();
        os.write(bytes);
        os.close();
    }

    private void sendHtml(HttpExchange exchange, String html) throws IOException {
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
        exchange.sendResponseHeaders(200, bytes.length);
        OutputStream os = exchange.getResponseBody();
        os.write(bytes);
        os.close();
    }

    private void sendError(HttpExchange exchange, int code, String message) throws IOException {
        byte[] bytes = ("{\"error\":\"" + message + "\"}").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(code, bytes.length);
        OutputStream os = exchange.getResponseBody();
        os.write(bytes);
        os.close();
    }

    private String recordingToJson(FullPlayData.Recording recording) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"playerName\":\"").append(escapeJson(recording.playerName)).append("\",");
        sb.append("\"playerUuid\":\"").append(escapeJson(recording.playerUuid)).append("\",");
        sb.append("\"worldName\":\"").append(escapeJson(recording.worldName)).append("\",");
        sb.append("\"triggerCheck\":\"").append(escapeJson(recording.triggerCheck)).append("\",");

        sb.append("\"chunks\":[");
        for (int i = 0; i < recording.chunks.size(); i++) {
            if (i > 0) sb.append(",");
            FullPlayData.ChunkData c = recording.chunks.get(i);
            sb.append("{\"cx\":").append(c.cx).append(",\"cz\":").append(c.cz).append(",");
            sb.append("\"yOff\":").append(c.yOffset).append(",");
            sb.append("\"yRange\":").append(c.yRange).append(",");
            sb.append("\"blocks\":[");
            for (int j = 0; j < c.blockIds.length; j++) {
                if (j > 0) sb.append(",");
                sb.append(c.blockIds[j]);
            }
            sb.append("]}");
        }
        sb.append("],");

        sb.append("\"blockChanges\":[");
        for (int i = 0; i < recording.blockChanges.size(); i++) {
            if (i > 0) sb.append(",");
            FullPlayData.BlockChange bc = recording.blockChanges.get(i);
            sb.append("{\"t\":").append(bc.tick);
            sb.append(",\"x\":").append(bc.x).append(",\"y\":").append(bc.y).append(",\"z\":").append(bc.z);
            sb.append(",\"m\":").append(bc.materialId).append("}");
        }
        sb.append("],");

        sb.append("\"projectiles\":[");
        for (int i = 0; i < recording.projectiles.size(); i++) {
            if (i > 0) sb.append(",");
            FullPlayData.ProjectileSnapshot ps = recording.projectiles.get(i);
            sb.append("{\"t\":").append(ps.tick);
            sb.append(",\"type\":\"").append(escapeJson(ps.type)).append("\"");
            sb.append(",\"x\":").append(safeDouble(ps.x)).append(",\"y\":").append(safeDouble(ps.y)).append(",\"z\":").append(safeDouble(ps.z));
            sb.append(",\"vx\":").append(safeDouble(ps.velX)).append(",\"vy\":").append(safeDouble(ps.velY)).append(",\"vz\":").append(safeDouble(ps.velZ));
            sb.append("}");
        }
        sb.append("],");

        sb.append("\"frames\":[");
        for (int i = 0; i < recording.frames.size(); i++) {
            if (i > 0) sb.append(",");
            FullPlayData.Frame f = recording.frames.get(i);
            sb.append("{\"tick\":").append(f.tick).append(",\"ts\":").append(f.timestamp).append(",");

            sb.append("\"players\":{");
            boolean firstP = true;
            for (java.util.Map.Entry<String, FullPlayData.PlayerSnapshot> entry : f.players.entrySet()) {
                if (!firstP) sb.append(",");
                firstP = false;
                FullPlayData.PlayerSnapshot ps = entry.getValue();
                sb.append("\"").append(escapeJson(entry.getKey())).append("\":{");
                sb.append("\"name\":\"").append(escapeJson(ps.name)).append("\",");
                sb.append("\"uuid\":\"").append(escapeJson(ps.uuid)).append("\",");
                sb.append("\"x\":").append(safeDouble(ps.x)).append(",");
                sb.append("\"y\":").append(safeDouble(ps.y)).append(",");
                sb.append("\"z\":").append(safeDouble(ps.z)).append(",");
                sb.append("\"yaw\":").append(safeFloat(ps.yaw)).append(",");
                sb.append("\"pitch\":").append(safeFloat(ps.pitch)).append(",");
                sb.append("\"vx\":").append(safeDouble(ps.velX)).append(",");
                sb.append("\"vy\":").append(safeDouble(ps.velY)).append(",");
                sb.append("\"vz\":").append(safeDouble(ps.velZ)).append(",");
                sb.append("\"g\":").append(ps.onGround).append(",");
                sb.append("\"hp\":").append(safeFloat(ps.health)).append(",");
                sb.append("\"food\":").append(ps.hunger).append(",");
                sb.append("\"sat\":").append(safeFloat(ps.saturation)).append(",");
                sb.append("\"gm\":").append(ps.gamemode).append(",");
                sb.append("\"held\":\"").append(escapeJson(ps.heldItem)).append("\"");
                sb.append(",\"armor\":[");
                for (int a = 0; a < 4; a++) {
                    if (a > 0) sb.append(",");
                    String armorPiece = (a < ps.armor.length && ps.armor[a] != null && !ps.armor[a].equals("AIR")) ? ps.armor[a] : "";
                    sb.append("\"").append(escapeJson(armorPiece)).append("\"");
                }
                sb.append("]");
                if (!ps.potionEffects.isEmpty()) {
                    sb.append(",\"effects\":[");
                    for (int e = 0; e < ps.potionEffects.size(); e++) {
                        if (e > 0) sb.append(",");
                        sb.append("\"").append(escapeJson(ps.potionEffects.get(e))).append("\"");
                    }
                    sb.append("]");
                }
                sb.append("}");
            }
            sb.append("},");

            if (!f.chat.isEmpty()) {
                sb.append("\"chat\":[");
                for (int c = 0; c < f.chat.size(); c++) {
                    if (c > 0) sb.append(",");
                    FullPlayData.ChatEntry ce = f.chat.get(c);
                    sb.append("{\"p\":\"").append(escapeJson(ce.player)).append("\",\"m\":\"").append(escapeJson(ce.message)).append("\"}");
                }
                sb.append("]");
            } else {
                sb.append("\"chat\":[]");
            }
            sb.append("}");
        }
        sb.append("]}");
        return sb.toString();
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    private static String safeDouble(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "0.0";
        return String.format(java.util.Locale.US, "%.3f", v);
    }

    private static String safeFloat(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "0.0";
        return String.format(java.util.Locale.US, "%.1f", v);
    }

    class ViewerHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/") || path.equals("/index.html")) {
                sendHtml(exchange, loadViewerHtml());
            } else {
                sendError(exchange, 404, "Not found");
            }
        }
    }

    class DataHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
                exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, OPTIONS");
                exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
                exchange.sendResponseHeaders(204, -1);
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            if (query == null) {
                sendError(exchange, 400, "Missing token parameter");
                return;
            }

            String token = null;
            for (String param : query.split("&")) {
                String[] kv = param.split("=", 2);
                if (kv.length == 2 && "token".equals(kv[0])) {
                    token = kv[1];
                }
            }

            if (token == null) {
                sendError(exchange, 400, "Missing token parameter");
                return;
            }

            FullPlayManager.SavedRecording sr = manager.getByToken(token);
            if (sr == null) {
                sendError(exchange, 404, "Recording not found or expired");
                return;
            }

            String json = recordingToJson(sr.recording);
            sendJson(exchange, json);
        }
    }

    class TokensHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
                exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, OPTIONS");
                exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type");
                exchange.sendResponseHeaders(204, -1);
                return;
            }

            String remoteAddr = exchange.getRemoteAddress().getAddress().getHostAddress();
            if (!"127.0.0.1".equals(remoteAddr) && !"0:0:0:0:0:0:0:1".equals(remoteAddr)
                    && !remoteAddr.equals("localhost")) {
                sendError(exchange, 403, "Forbidden: tokens endpoint is localhost-only");
                return;
            }

            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (FullPlayManager.SavedRecording sr : manager.getAllSaved()) {
                if (!first) sb.append(",");
                first = false;
                sb.append("{\"token\":\"").append(sr.token).append("\",");
                sb.append("\"player\":\"").append(sr.recording.playerName).append("\",");
                sb.append("\"check\":\"").append(sr.recording.triggerCheck).append("\",");
                sb.append("\"frames\":").append(sr.recording.frames.size()).append(",");
                sb.append("\"created\":").append(sr.createdAt).append("}");
            }
            sb.append("]");
            sendJson(exchange, sb.toString());
        }
    }
}
