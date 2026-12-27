# [CybrixGuard plugin](https://guard.cybrixlabs.in/)

Checks every player's IP address with CybrixGuard before they join, and turns away VPNs, proxies and known abusers. One jar runs on every platform below.

| Platform | Versions | Java |
|---|---|---|
| Bukkit, Spigot, Paper, Purpur, Folia, Canvas | Minecraft 1.8 and later | 8 and later |
| BungeeCord, Waterfall | 1.16 and later | 8 and later |
| Velocity | 3.1.1 and later | 11 and later |

Your server software may need a newer Java than this. The plugin works with whichever one it uses.

## Install

1. Put `CybrixGuard-1.1.0.jar` in the `plugins` folder and restart the server.
2. Open <https://guard.cybrixlabs.in/dashboard/keys>, name your server and choose **Get link code**.
3. Run the command it shows, in game or in the console: `/cybrixguard link ABCD-2345`

That is all. The code works once, for 15 minutes, and saves an API key in `config.yml` for you. Until a server is linked, nobody is checked and the console says so.

**Running a proxy?** Install the plugin on Velocity or BungeeCord only, not on the servers behind it. They would check every player a second time, or see only the proxy's address.

**Behind TCPShield or another DDoS filter?** Set up its real-IP support first. Otherwise the plugin checks the filter's address instead of the player's.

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
| `when-unavailable` | `allow` | `allow` or `deny` players when CybrixGuard cannot answer |
| `unavailable-message` | see file | What players see when that is `deny` |
| `timeout-seconds` | `8` | Longest wait for an answer, 1 to 20 |
| `api-url` | `https://guard.cybrixlabs.in` | Change only if you host CybrixGuard yourself |

Keep each setting on one line.

## What it sends

For each player who joins: their IP address, username and UUID. You see them on the Players page of your dashboard, and so can the CybrixGuard admins. Tell your players about this if the law where you are requires it.

## Good to know

- On Velocity and BungeeCord the check runs after Mojang has confirmed the account, so the names on your Players page are real. In offline mode anyone can use any name.
- At most three players per IP address are reported in ten minutes, so a crowd of bots cannot use up your quota. Everyone is still checked.
- Clean results are remembered for 10 minutes and flagged ones for 1 minute, so repeat joins cost no quota. After you whitelist a player in the dashboard, they can join within a minute.
- Private and local addresses are never checked.
- "PKIX path building failed" in the console means your Java is too old to trust the site's certificate. Update it; Java 8 needs at least 8u141.

## Build

Needs JDK 11 or later and Maven:

```
mvn package
```

The jar appears in `target/`. The build also runs the tests.
