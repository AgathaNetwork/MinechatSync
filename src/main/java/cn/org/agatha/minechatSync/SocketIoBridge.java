package cn.org.agatha.minechatSync;

import io.socket.client.Ack;
import io.socket.client.IO;
import io.socket.client.Socket;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;
import org.json.JSONObject;

import java.net.URI;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Socket.IO bridge for Minechat global chat.
 *
 * Backend (mcSocket.js):
 * - path: /mc
 * - Minecraft -> Minechat: emit event "mc.global.message" with payload { text, sender: { minecraftId|uuid, username|name }, mcMessageId? }
 * - Minechat -> Minecraft: receives event "minechat.global.message" with payload { id, text, from?, createdAt? }
 */
public final class SocketIoBridge {

    private final JavaPlugin plugin;
    private final String endpoint;
    private final String path;
    private final String serverId;
    private final String inboundPrefix;

    private final AtomicBoolean closing = new AtomicBoolean(false);

    private Socket socket;

    public SocketIoBridge(
            JavaPlugin plugin,
            String endpoint,
            String path,
            String serverId,
            String inboundPrefix
    ) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
        this.path = Objects.requireNonNull(path, "path");
        this.serverId = Objects.requireNonNull(serverId, "serverId");
        this.inboundPrefix = inboundPrefix == null ? "" : inboundPrefix;
    }

    public void connect(
            boolean reconnection,
            int reconnectionAttempts,
            long reconnectionDelayMs,
            long reconnectionDelayMaxMs,
            long timeoutMs
    ) {
        closing.set(false);

        try {
            final IO.Options opts = new IO.Options();
            opts.path = path;
            opts.reconnection = reconnection;
            opts.reconnectionAttempts = reconnectionAttempts;
            opts.reconnectionDelay = reconnectionDelayMs;
            opts.reconnectionDelayMax = reconnectionDelayMaxMs;
            opts.timeout = timeoutMs;

            socket = IO.socket(URI.create(endpoint), opts);

            socket.on(Socket.EVENT_CONNECT, args -> plugin.getLogger().info("Socket.IO connected"));
            socket.on(Socket.EVENT_DISCONNECT, args -> {
                if (!closing.get()) {
                    plugin.getLogger().warning("Socket.IO disconnected");
                }
            });
            socket.on(Socket.EVENT_CONNECT_ERROR, args -> {
                if (!closing.get()) {
                    plugin.getLogger().warning("Socket.IO connect_error: " + (args != null && args.length > 0 ? String.valueOf(args[0]) : "unknown"));
                }
            });

            // Minechat -> Minecraft
            socket.on("minechat.global.message", args -> {
                try {
                    if (args == null || args.length == 0 || args[0] == null) return;

                    final JSONObject obj = toJson(args[0]);
                    if (obj == null) return;

                    // Echo-loop protection: if backend includes originId/source, honor it.
                    final String originId = obj.optString("originId", "");
                    final String source = obj.optString("source", "");
                    if (serverId.equals(originId) || "minecraft".equalsIgnoreCase(source)) return;

                    final String text = obj.optString("text", "").trim();
                    if (text.isEmpty()) return;

                    final String fromName = extractFromName(obj);
                    final String msg = inboundPrefix + (fromName == null ? text : (fromName + ": " + text));

                    Bukkit.getScheduler().runTask(plugin, () -> Bukkit.broadcastMessage(msg));
                } catch (Exception e) {
                    plugin.getLogger().warning("Failed to handle minechat.global.message: " + e.getMessage());
                }
            });

            socket.connect();
        } catch (Exception e) {
            plugin.getLogger().severe("Failed to init Socket.IO client: " + e.getMessage());
        }
    }

    public boolean isConnected() {
        return socket != null && socket.connected();
    }

    /**
     * Emit a chat message to backend and wait for Socket.IO ack.
     * The ack handler is invoked on Socket.IO thread (NOT Bukkit main thread).
     */
    public void sendMinecraftChatWithAck(UUID playerUuid, String playerName, String text, Consumer<JSONObject> ackHandler) {
        final Socket s = socket;
        if (s == null || !s.connected()) {
            if (ackHandler != null) ackHandler.accept(null);
            return;
        }
        if (text == null) {
            if (ackHandler != null) ackHandler.accept(null);
            return;
        }

        final String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            if (ackHandler != null) ackHandler.accept(null);
            return;
        }

        final JSONObject payload = new JSONObject();
        payload.put("text", trimmed);
        payload.put("originId", serverId);
        payload.put("source", "minecraft");

        final JSONObject sender = new JSONObject();
        sender.put("uuid", String.valueOf(playerUuid));
        sender.put("minecraftId", String.valueOf(playerUuid));
        sender.put("username", playerName);
        sender.put("name", playerName);
        payload.put("sender", sender);

        payload.put("mcMessageId", UUID.randomUUID().toString());

        try {
            // Socket.IO ack: backend calls ack({ ok, messageId, audit })
            s.emit("mc.global.message", payload, new Ack() {
                @Override
                public void call(Object... ackArgs) {
                    JSONObject ackObj = null;
                    try {
                        if (ackArgs != null && ackArgs.length > 0 && ackArgs[0] != null) {
                            ackObj = toJson(ackArgs[0]);
                        }
                    } catch (Exception ignored) {
                    }

                    try {
                        if (ackHandler != null) ackHandler.accept(ackObj);
                    } catch (Exception ignored) {
                    }
                }
            });
        } catch (Exception e) {
            if (ackHandler != null) ackHandler.accept(null);
        }
    }

    /**
     * Fire-and-forget (no audit).
     */
    public void sendMinecraftChat(UUID playerUuid, String playerName, String text) {
        sendMinecraftChatWithAck(playerUuid, playerName, text, null);
    }

    public void close() {
        closing.set(true);
        final Socket s = socket;
        socket = null;
        if (s == null) return;

        try {
            s.off();
        } catch (Exception ignored) {
        }
        try {
            s.disconnect();
        } catch (Exception ignored) {
        }
        try {
            s.close();
        } catch (Exception ignored) {
        }
    }

    private static JSONObject toJson(Object any) {
        if (any instanceof JSONObject) return (JSONObject) any;
        if (any instanceof String) {
            try {
                return new JSONObject((String) any);
            } catch (Exception ignored) {
                return null;
            }
        }
        // io.socket may pass Map
        try {
            return new JSONObject(any);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String extractFromName(JSONObject obj) {
        final Object fromObj = obj.opt("from");
        if (fromObj instanceof JSONObject fromJson) {
            final String username = fromJson.optString("username", "").trim();
            if (!username.isEmpty()) return username;
        }
        final String username = obj.optString("username", "").trim();
        if (!username.isEmpty()) return username;
        final String name = obj.optString("name", "").trim();
        if (!name.isEmpty()) return name;
        return null;
    }
}
