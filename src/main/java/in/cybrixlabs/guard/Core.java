package in.cybrixlabs.guard;

import java.net.InetAddress;
import java.util.UUID;

/** What the installed jar calls in a downloaded version. Never change this, nor Guard's constructor: old jars load new code through them. */
public interface Core {
    String check(InetAddress address, String player, UUID uuid);

    String command(String[] args);
}
