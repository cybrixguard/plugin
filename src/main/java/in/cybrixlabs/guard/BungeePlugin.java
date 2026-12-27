package in.cybrixlabs.guard;

import java.net.InetSocketAddress;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.event.LoginEvent;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.event.EventHandler;

/** BungeeCord, Waterfall and other forks. */
public final class BungeePlugin extends Plugin implements Listener {
    private Core guard;

    @Override
    public void onEnable() {
        guard = Loader.start(getDataFolder(), getLogger()::info, getLogger()::warning);
        getProxy().getPluginManager().registerListener(this, this);
        getProxy().getPluginManager().registerCommand(this, new Command("cybrixguard", "cybrixguard.admin", "cguard") {
            @Override
            public void execute(CommandSender sender, String[] args) {
                async(() -> sender.sendMessage(TextComponent.fromLegacyText(guard.command(args))));
            }
        });
    }

    private void async(Runnable task) {
        getProxy().getScheduler().runAsync(this, task);
    }

    // After Mojang confirmed the account, so nobody can put a stranger's name on the player list.
    @EventHandler
    public void onLogin(LoginEvent event) {
        InetSocketAddress address = event.getConnection().getAddress();
        if (event.isCancelled() || address == null) return;
        event.registerIntent(this); // holds the login while the check runs on another thread
        async(() -> {
            try {
                String kick = guard.check(address.getAddress(), event.getConnection().getName(), event.getConnection().getUniqueId());
                if (kick != null) {
                    event.setCancelReason(TextComponent.fromLegacyText(kick));
                    event.setCancelled(true);
                }
            } finally {
                event.completeIntent(this);
            }
        });
    }
}
