package in.cybrixlabs.guard;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.ResultedEvent;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import java.nio.file.Path;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.slf4j.Logger;

/** Velocity 3 and later. */
public final class VelocityPlugin {
    private final ProxyServer server;
    private final Logger logger;
    private final Path folder;
    private Core guard;

    @Inject
    public VelocityPlugin(ProxyServer server, Logger logger, @DataDirectory Path folder) {
        this.server = server;
        this.logger = logger;
        this.folder = folder;
    }

    @Subscribe
    public void onStart(ProxyInitializeEvent event) {
        guard = Loader.start(folder.toFile(), logger::info, logger::warn);
        CommandManager commands = server.getCommandManager();
        commands.register(commands.metaBuilder("cybrixguard").aliases("cguard").build(), new SimpleCommand() {
            @Override
            public void execute(Invocation call) {
                server.getScheduler().buildTask(VelocityPlugin.this,
                    () -> call.source().sendMessage(text(guard.command(call.arguments())))).schedule();
            }

            @Override
            public boolean hasPermission(Invocation call) {
                return call.source().hasPermission("cybrixguard.admin");
            }
        });
    }

    // After Mojang confirmed the account, so nobody can put a stranger's name on the player list.
    @Subscribe
    public EventTask onLogin(LoginEvent event) {
        if (guard == null || !event.getResult().isAllowed()) return null;
        return EventTask.async(() -> {
            String kick = guard.check(event.getPlayer().getRemoteAddress().getAddress(), event.getPlayer().getUsername(), event.getPlayer().getUniqueId());
            if (kick != null) event.setResult(ResultedEvent.ComponentResult.denied(text(kick)));
        });
    }

    private static Component text(String legacy) {
        return LegacyComponentSerializer.legacySection().deserialize(legacy);
    }
}
