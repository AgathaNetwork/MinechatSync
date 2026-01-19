package cn.org.agatha.minechatSync;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.json.JSONObject;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Audit-first chat bridge:
 * user chat -> backend audit -> (passed ? send to Minecraft : swallow)
 */
public final class ChatListener implements Listener {

    private final MinechatSync plugin;
    private final SocketIoBridge bridge;
    private final boolean forwardCommands;

    // Max wait time for backend audit ack. If timeout, swallow.
    private final long auditTimeoutTicks;

    public ChatListener(MinechatSync plugin, SocketIoBridge bridge, boolean forwardCommands) {
        this.plugin = plugin;
        this.bridge = bridge;
        this.forwardCommands = forwardCommands;
        this.auditTimeoutTicks = 20L * 10L; // 10s
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        final Player player = event.getPlayer();
        final UUID uuid = player.getUniqueId();
        final String playerName = player.getName();
        final String text = PlainTextComponentSerializer.plainText().serialize(event.message());

        if (!forwardCommands && text.startsWith("/")) return;

        // Block the original message; we'll re-broadcast only if audit passes.
        event.setCancelled(true);

        final Component original = event.message();
        final AtomicBoolean done = new AtomicBoolean(false);

        // Timeout safeguard: if backend never responds, swallow the message.
        Bukkit.getScheduler().runTaskLater(plugin, () -> done.set(true), auditTimeoutTicks);

        bridge.sendMinecraftChatWithAck(uuid, playerName, text, (JSONObject ack) -> {
            if (done.getAndSet(true)) return;

            final boolean ok = ack != null && ack.optBoolean("ok", false);
            final JSONObject audit = ack != null ? ack.optJSONObject("audit") : null;
            final boolean auditEnabled = audit != null && audit.optBoolean("enabled", false);
            final boolean auditPassed = audit == null || !auditEnabled || audit.optBoolean("passed", false);

            // Only allow the chat to appear in Minecraft if backend says ok and audit passed.
            if (!ok || !auditPassed) return;

            Bukkit.getScheduler().runTask(plugin, () -> {
                // Re-send using paper chat pipeline on main thread.
                // Use a simple broadcast to keep behavior predictable.
                Bukkit.broadcastMessage("<" + playerName + "> " + PlainTextComponentSerializer.plainText().serialize(original));
            });
        });
    }
}
