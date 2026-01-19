package cn.org.agatha.minechatSync;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.UUID;

public final class MinechatSync extends JavaPlugin {

    private SocketIoBridge bridge;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        // Ensure we have a stable serverId for echo-loop prevention
        String serverId = getConfig().getString("identity.serverId", "").trim();
        if (serverId.isEmpty()) {
            serverId = UUID.randomUUID().toString();
            getConfig().set("identity.serverId", serverId);
            saveConfig();
        }

        final String endpoint = getConfig().getString("socket.endpoint", "http://localhost:3000").trim();
        final String path = getConfig().getString("socket.path", "/mc").trim();
        final boolean reconnection = getConfig().getBoolean("socket.reconnection", true);
        final int reconnectionAttempts = getConfig().getInt("socket.reconnectionAttempts", 0);
        final long reconnectionDelayMs = getConfig().getLong("socket.reconnectionDelayMs", 1000L);
        final long reconnectionDelayMaxMs = getConfig().getLong("socket.reconnectionDelayMaxMs", 5000L);
        final long timeoutMs = getConfig().getLong("socket.timeoutMs", 20000L);

        final String inboundPrefix = getConfig().getString("chat.inboundPrefix", "[Minechat] ");
        final boolean forwardCommands = getConfig().getBoolean("chat.forwardCommands", false);

        bridge = new SocketIoBridge(this, endpoint, path, serverId, inboundPrefix);
        bridge.connect(reconnection, reconnectionAttempts, reconnectionDelayMs, reconnectionDelayMaxMs, timeoutMs);

        Bukkit.getPluginManager().registerEvents(new ChatListener(this, bridge, forwardCommands), this);

        getLogger().info("MinechatSync enabled. endpoint=" + endpoint + " path=" + path);
    }

    @Override
    public void onDisable() {
        if (bridge != null) {
            bridge.close();
            bridge = null;
        }
    }
}
