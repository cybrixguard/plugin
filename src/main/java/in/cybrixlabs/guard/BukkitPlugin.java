package in.cybrixlabs.guard;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Bukkit, Spigot, Paper, Purpur, Folia, Canvas and other forks. */
public final class BukkitPlugin extends JavaPlugin {
    private Core guard;

    @Override
    public void onEnable() {
        guard = Loader.start(getDataFolder(), getLogger()::info, getLogger()::warning);
        getServer().getPluginManager().registerEvents(new LoginListener(guard), this);
    }

    @Override
    public boolean onCommand(final CommandSender sender, Command command, String label, final String[] args) {
        // A plain thread, because Folia has no Bukkit scheduler.
        new Thread(() -> sender.sendMessage(guard.command(args)), "CybrixGuard command").start();
        return true;
    }

    static final class LoginListener implements Listener {
        private final Core guard;

        LoginListener(Core guard) {
            this.guard = guard;
        }

        // Late, so players refused by a ban or the server whitelist cost no quota. The server fires this off the main thread.
        @EventHandler(priority = EventPriority.HIGH)
        public void onPreLogin(AsyncPlayerPreLoginEvent event) {
            if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
            String kick = guard.check(event.getAddress(), event.getName(), event.getUniqueId());
            if (kick != null) event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, kick);
        }
    }
}
