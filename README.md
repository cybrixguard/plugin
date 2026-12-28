<img width="2090" height="480" alt="logo-full" src="https://github.com/user-attachments/assets/2c6f06b4-fe69-40db-bc84-25f1ea463ab9" />

# CybrixGuard plugin

Checks every player's IP address with CybrixGuard before they join, and turns away VPNs, proxies and known abusers. One jar runs on every platform below.

| Platform | Versions | Java |
|---|---|---|
| Bukkit, Spigot, Paper, Purpur, Folia, Canvas | Minecraft 1.8 and later | 8 and later |
| BungeeCord, Waterfall | 1.16 and later | 8 and later |
| Velocity | 3.1.1 and later | 11 and later |

Your server software may need a newer Java than this. The plugin works with whichever one it uses.

## Install

1. Put `CybrixGuard.jar` in the `plugins` folder and restart the server.
2. Open <https://guard.cybrixlabs.in/dashboard/minecraft>, name your server and choose **Get link code**.
3. Run the command it shows, in game or in the console: `/cybrixguard link ABCD-2345`

That is all. The code works once, for 15 minutes, and saves an API key in `config.yml` for you. Until a server is linked, nobody is checked and the console says so.

**Running a proxy?** Install the plugin on Velocity or BungeeCord only, not on the servers behind it. They would check every player a second time, or see only the proxy's address.

**Behind TCPShield or another DDoS filter?** Set up its real-IP support first. Otherwise the plugin checks the filter's address instead of the player's.

## Updates

At every start the plugin gets the newest version from this repository's releases and runs it right away. The jar in your `plugins` folder stays as it is, so your server's plugin list keeps showing the version you installed. The console says which one is running.

Only versions signed by CybrixGuard are used. If GitHub cannot be reached, the last downloaded version runs, or else the installed one. To stay on the installed version, set `auto-update: false` in `config.yml` and restart.

Came from 1.3.0 or older? Those do not update themselves. Replace the jar by hand once.

## Commands

All of them need the `cybrixguard.admin` permission, which operators have by default on Bukkit servers. `/cguard` works too.

- `/cybrixguard link <code>` links this server to your account. Linking again replaces the old key.
- `/cybrixguard reload` reads the config again and forgets stored results.
- `/cybrixguard check <ip>` shows the score of an address.

## Config

| Setting | Default | Meaning |
|---|---|---|
| `api-key` | empty | Filled in by `/cybrixguard link`. You can also paste a key yourself |
| `kick-message` | see file | What a blocked player sees. Colours use `&`, a new line is `\n` |
| `timeout-seconds` | `8` | Longest wait for an answer, 1 to 20 |
| `auto-update` | `true` | Get new versions from GitHub at every start |
| `api-url` | `https://guard.cybrixlabs.in` | Change only if you host CybrixGuard yourself |

Keep each setting on one line.

## What it sends

For each player who joins: their IP address, username and UUID. You see them on the Players page of your dashboard, and so can the CybrixGuard admins. Tell your players about this if the law where you are requires it.

## Good to know

- On Velocity and BungeeCord the check runs after Mojang has confirmed the account, so the names on your Players page are real. In offline mode anyone can use any name.
- You can whitelist players by username in the dashboard. They pass from any IP address, and others on the same address are still checked. Only use this in online mode.
- At most three players per IP address are reported in ten minutes, or ten per minute when it is flagged, so a crowd of bots cannot use up your quota. Everyone is still checked.
- Clean results are remembered for 10 minutes and flagged ones for 1 minute, so repeat joins cost no quota. After you whitelist a player in the dashboard, they can join within a minute.
- When CybrixGuard cannot be reached or your daily quota is used up, players are let in unchecked. The plugin tries again within a minute.
- Private and local addresses are never checked.
- "PKIX path building failed" in the console means your Java is too old to trust the site's certificate. Update it; Java 8 needs at least 8u141.

## Build

Needs JDK 11 or later and Maven:

```
mvn package
```

The jar appears in `target/`.

## Release

Servers pick up a release at their next start, so try the jar on your own server first.

1. Raise the version in `pom.xml`, then run `mvn package` and `java Release.java`. The second one signs the jar.
2. Make a GitHub release and upload both `target/CybrixGuard.jar` and `target/CybrixGuard.jar.sig`. Keep these names.

To take a bad release back, delete it on GitHub. Servers return to the release before it at their next start.

The signing key is in `.cybrixguard` in your user folder. Keep a backup and never share it. Without it no installed plugin accepts an update again.

`Loader`, `Core` and the platform classes are not replaced by updates. A change to those reaches a server only with a new jar in its `plugins` folder.
