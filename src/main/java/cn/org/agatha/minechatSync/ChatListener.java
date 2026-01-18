package cn.org.agatha.minechatSync;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Mirrors in-game chat to Minechat through Socket.IO.
 */
public final class ChatListener implements Listener {

    private final SocketIoBridge bridge;
    private final boolean forwardCommands;

    public ChatListener(SocketIoBridge bridge, boolean forwardCommands) {
        this.bridge = bridge;
        this.forwardCommands = forwardCommands;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        final Player player = event.getPlayer();
        final String text = PlainTextComponentSerializer.plainText().serialize(event.message());

        if (!forwardCommands && text.startsWith("/")) return;

        bridge.sendMinecraftChat(player.getUniqueId(), player.getName(), text);
    }
}
