# Veylock

![Minecraft](https://img.shields.io/badge/Minecraft-1.8%20%E2%80%93%2026.4.1-62B47A)
![Plugin](https://img.shields.io/badge/plugin-Paper%20%7C%20Spigot%20%7C%20Purpur%20%7C%20Folia%20%7C%20Velocity-blue)
![Mod](https://img.shields.io/badge/mod-Fabric%20%7C%20NeoForge%20%7C%20Forge-8A5CF6)
![License](https://img.shields.io/badge/license-GPL--3.0-informational)

Premium, offline and Bedrock authentication for **Paper**, **Spigot**, **Purpur**, **Folia**, **Velocity**, **Fabric**, **NeoForge** and **Forge**, from Minecraft **1.8** to **26.4.1**.

Made by **unknown**: <https://unknownofc.com/>

| Player | What happens |
|---|---|
| **Premium** (Mojang account) | Verified by Mojang and joins with the real name and skin. No `/login`. |
| **Offline** (cracked launcher) | Joins as `+Name` and logs in with a password: in a window before the world loads (Minecraft 1.21.6+), or with `/register` and `/login`. |
| **Bedrock** (Geyser + Floodgate) | Verified by Xbox Live through Floodgate and joins automatically. |

## Download

Official builds are only published here:

| Where | Link |
|---|---|
| [GitHub Releases](../../releases) | Every version with its changelog |
| [unknownofc.com](https://unknownofc.com/veylock) | The author's website |
| [Spigotmc](https://www.spigotmc.org/resources/veylock.141650/) |  Spigotmc download page |
| [Modrinth](https://modrinth.com/plugin/veylock) | Modrinth download page (soon) |

Copies from any other site are not made by me and may be modified or unsafe. An authentication plugin sees every password on your server, so only download it from the links above, or build it yourself from this repository.

### Which file do I need?

| Your server | File |
|---|---|
| **Paper**, **Purpur**, **Folia** 1.19.2 to 26.4.1, and every **Velocity** proxy | `Veylock-1.2.0.jar` |
| **Paper**, **Purpur**, **Spigot** 1.8 to 1.18.2 | `Veylock-legacy-1.2.0.jar` |
| **Fabric**, **NeoForge**, **Forge** 26.1 to 26.4.1 | `Veylock-mod-26.x-1.2.0.jar` |
| **Fabric**, **NeoForge**, **Forge** 1.21.11 | `Veylock-mod-1.21.11-1.2.0.jar` |
| **Fabric**, **NeoForge**, **Forge** 1.21.4 | `Veylock-mod-1.21.4-1.2.0.jar` |
| **Fabric**, **NeoForge**, **Forge** 1.21 and 1.21.1 | `Veylock-mod-1.21.1-1.2.0.jar` |
| **Fabric**, **NeoForge**, **Forge** 1.20 and 1.20.1 | `Veylock-mod-1.20.1-1.2.0.jar` |
| **Fabric**, **Forge** 1.19.1 and 1.19.2 | `Veylock-mod-1.19.2-1.2.0.jar` |
| **Fabric**, **Forge** 1.16.5 | `Veylock-mod-1.16.5-1.2.0.jar` |

**After installing, look for `Veylock 1.2.0 enabled` in the console.** The file for old versions refuses to work on newer servers and lets nobody in until you use the right one. The other way round is dangerous: a server with 1.18.2 or older cannot load the file for new versions at all, and then nothing protects your players.

What changed in each version: [`CHANGELOG.md`](CHANGELOG.md).

---

## Features

- **Login window.** Players with Minecraft 1.21.6 or newer register and log in inside a normal game window *before* they enter the world. The world is not loaded for them until the password is right. Older clients use the chat commands.
- **Two-factor login.** Players protect their account with `/2fa`: an authenticator app, an **Approve** button in a Discord message, or a code by email. Everybody gets one-time recovery codes. Staff can be forced to use it with a permission.
- **Offline name prefix.** A premium `Steve` and an offline `Steve` can both play. The offline one is `+Steve`, with its own account, UUID, inventory and permissions, and everyone can see who is who. The prefix can be changed.
- **UUIDs that never change.** Each account gets one UUID forever. Mojang name changes, `/premium`, `/cracked` and renames keep the same account and data. Two accounts can never share a UUID.
- **Name protection.** A premium name can only be used by its owner. New offline names that look like an existing one in Minecraft's font (`AIi`, `A1i`, `Al1` for `Ali`) are refused.
- **Nothing leaks before the login.** A player who has not logged in yet waits at the world spawn, so nobody can type your name to find your base. Their client cannot use any operator, block, item or menu packet, and messages of client mods reach other plugins only after the login.
- **Guess protection.** Wrong passwords lock strangers out, not the owner who joins from the usual address. Limits per address count a whole home network, on IPv6 too.
- **Email linking.** Offline players link an email and prove it is theirs with a 6-digit code. A forgotten password can then be reset by email.
- **Discord linking.** A built-in bot adds the `/link` and `/unlink` slash commands. No other plugin is needed.
- **Account menu.** `/account` opens a window to change the password, turn on two-factor login, link Discord or log out.
- **Join rules by domain**, actions after login, pause-menu links, "last login" notice, return to the last server (Velocity), and more in `config.yml`.
- **Permissions for everything**, ready for LuckPerms, plus in-game notifications for admins.
- **Storage:** FILE (built in, no setup), SQLite, MySQL or MariaDB.
- **Import** from AuthMe, FastLogin and nLogin. Old passwords keep working.
- **Developer API**, a Paper login event and PlaceholderAPI placeholders.
- **Light on the server.** Passwords, storage and network never run on the main thread. Password hashing uses a small, capped thread pool. Mojang lookups are cached.
- **Fail-closed.** If something breaks, players are refused instead of being let in unverified.
- **The same accounts everywhere.** Plugin, proxy and mod use the same files, database, configuration and commands. A server can move from one to another and keep every account.

---

## Requirements

| Software | Versions | Java | How offline players log in |
|---|---|---|---|
| **Paper**, **Purpur** | 1.21.7 to 26.4.1 | 21+ | Login window, or chat for older clients |
| **Paper**, **Purpur** | 1.19.2 to 1.21.6 | 17+ | Chat commands |
| **Folia** | 1.20.1 to 26.3 | 17+ | Login window from 1.21.7, chat commands before |
| **Velocity** | 3.4 and newer | 17+ | Login window with Velocity 4.4, for every backend version |
| **Paper**, **Purpur**, **Spigot** | 1.8 to 1.18.2 | 8+ | Chat commands |
| **Fabric**, **NeoForge**, **Forge** | 26.1 to 26.4.1, 1.21.11 | 25 / 21 | Login window |
| **Fabric**, **NeoForge**, **Forge** | 1.21.4, 1.21.1, 1.20.1, 1.19.2, 1.16.5 | 21 / 17 / 8 | Chat commands in a waiting room |

- Use the Java version your server software asks for.
- The window appears for clients with 1.21.6 or newer. Everybody else uses `/register` and `/login`.
- Optional: **Geyser + Floodgate** (Bedrock), **ViaVersion**, **PlaceholderAPI**, **LuckPerms** or any other permissions plugin.
- Do not run it together with AuthMe, FastLogin, nLogin, LibreLogin, EasyAuth or another login plugin or mod. Veylock replaces them; use `/veylock import` to move their accounts.

### What was really tested

Test players registered, logged in, attacked and disconnected on real servers with this version:

| Software | Versions that were run |
|---|---|
| **Paper** | 1.17.1, 1.18.2, 1.19.2, 1.20.1, 1.21.1, 1.21.4, 1.21.11, 26.3, 26.4.1 |
| **Folia** | 1.20.1, 1.21.4, 1.21.11, 26.3 |
| **Velocity** | 4.4, with Paper 1.17.1 to 26.4.1 behind it |
| **Fabric** | 1.16.5, 1.19.2, 1.20.1, 1.21.1, 1.21.4, 1.21.11, 26.1.2, 26.3, 26.4.1 |
| **NeoForge** | 1.20.1, 1.21.1, 1.21.4, 1.21.11, 26.4.1 (beta) |
| **Forge** | 1.16.5, 1.19.2, 1.20.1, 1.21.1, 1.21.4, 1.21.11, 26.4.1 |

- **The plugin on Minecraft 1.8 to 1.16.5 was not run on a real server yet.** It was checked on Java 8 against the real Spigot API and the real network, login and log libraries of 1.8.8, 1.12.2 and 1.16.5. Try it on a test server first, and open an issue if something is wrong.
- The test players speak the real protocol, but they are not the game itself. Purpur, plain Spigot, LuckPerms and Bedrock players through Geyser were not run.
- **With other plugins:** ViaVersion, ViaBackwards, ProtocolLib and PlaceholderAPI on Paper 1.18.2, 1.20.1, 1.21.4 and 26.4.1, and EssentialsX on 1.21.4 and 26.4.1. Through ViaVersion, clients from 1.16.5 to 1.21.11 played on 26.4.1, and clients up to 1.21.11 on 1.20.1 and 1.18.2.
- **With other mods:** Fabric API on every Fabric version, Carpet and Krypton on 1.20.1 and 1.21.1, and FabricProxy-Lite behind Velocity on 1.20.1, 1.21.1 and 26.4.1.
- **Over a slow connection:** on Paper, Folia, Velocity, Fabric, NeoForge and Forge, players who never stop moving and keep chatting logged in with 80 to 100 ms of delay in each direction.
- **NeoForge 26.4.1 is still a beta.** With build 26.4.1.7 about every fourth join of a player *without* NeoForge on the client ends with "Network Protocol Error". That happens without Veylock too, and joining again works.
- Versions between the tested ones use the same API and should work the same.
- On Folia 1.21.8 and older the waiting place is reached a moment after joining, not before it.

---

## Install — Velocity network (recommended)

```
Player ──► Velocity (Veylock, Geyser, Floodgate) ──► Paper servers (Veylock)
```

**1. Velocity** — `velocity.toml`:

```toml
online-mode = false                    # Veylock decides premium/offline for each player
force-key-authentication = false
player-info-forwarding-mode = "modern"
forwarding-secret-file = "forwarding.secret"
```

- Put `Veylock-1.2.0.jar` in Velocity's `plugins/` folder (with Geyser-Velocity and Floodgate-Velocity if you want Bedrock; Geyser `auth-type: floodgate`).
- Start Velocity once. It creates `plugins/veylock/proxy-secret.txt`.

**2. Every Paper server** behind the proxy:

- `server.properties`: `online-mode=false`
- `config/paper-global.yml`:

```yaml
proxies:
  velocity:
    enabled: true
    online-mode: false
    secret: "the content of Velocity's forwarding.secret"
```

- Put the **same** `Veylock-1.2.0.jar` in `plugins/` (or `Veylock-legacy-1.2.0.jar` on servers with 1.18.2 or older). It detects backend mode by itself.
- In `plugins/Veylock/config.yml`, paste the content of `proxy-secret.txt`:

```yaml
backend:
  proxy-secret: "paste it here"
```

- Block the Paper ports from the internet with a firewall so players can only join through Velocity.

**Servers with 1.8 to 1.18.2 behind Velocity:**

| Server | Velocity's `player-info-forwarding-mode` | On the server |
|---|---|---|
| 1.13 to 1.18.2 | `modern` | `paper.yml`: `settings.velocity-support` with `enabled: true`, `online-mode: false` and the `secret` |
| 1.8 to 1.12.2 | `legacy` | `spigot.yml`: `settings.bungeecord: true` |

With `legacy` forwarding also set `settings.bungee-online-mode: false` in `paper.yml` if that option exists, or Paper refuses names such as `+Steve`. The console tells you when this is needed. With `legacy` forwarding the firewall is not optional: without it anybody can pretend to come from the proxy. Veylock still asks its own signed question to the proxy, so nobody gets logged in that way.

**Fabric, NeoForge and Forge servers behind Velocity** do not need Veylock, because players log in on the proxy before they get there:

- Minecraft 1.21.6 and newer use the login window.
- Older clients need an [auth server](#install--velocity-network-recommended): any Paper server with Veylock, listed in `proxy.auth-servers`. Without one they are disconnected.
- Install a forwarding mod that refuses direct connections: FabricProxy-Lite, NeoVelocity or Proxy-Compatible-Forge.

If the Veylock mod is installed on such a server too, it sees the forwarding mod and turns itself off. A forwarding mod without a secret protects nothing, so then Veylock stays on and says so in the console.

Players with the login window log in on the proxy, before they reach any server.

**Optional login (limbo) server.** To keep players who are not logged in away from your real servers:

```yaml
proxy:
  auth-servers: ["auth"]
  after-login-server: [lobby1, lobby2]
  after-login-choice: least-players   # first | least-players
  return-to-last-server: true
```

---

## Install — a single Paper server (no proxy)

Put the jar in `plugins/` and restart. This works out of the box:

- The login window (server 1.21.7+), `/register` and `/login`, and every protection
- Bedrock players (Geyser-Spigot and Floodgate as plugins on the same server)
- Permanent UUIDs, the offline prefix, email and Discord

**Premium auto-login without Velocity (optional):** set `premium.verify-without-proxy: true` and restart. It needs `online-mode=false` in `server.properties` and `bungeecord: false` in `spigot.yml`. The console then prints `Premium auto-login without proxy is ON`, or the exact reason it stayed off. While it is off, premium players simply use a password, and nothing is left open.

---

## Install — Minecraft 1.8 to 1.18.2

Put `Veylock-legacy-1.2.0.jar` in `plugins/` and restart. Everything except the login window and the pause-menu links works as described on this page: `/register` and `/login`, two-factor login, email, Discord, the offline prefix, permanent UUIDs, protection of the base, premium auto-login without a proxy, imports and permissions.

- When you update the server to 1.19.2 or newer, replace the file with `Veylock-1.2.0.jar`. Accounts and settings stay.
- These clients do not tell the server which account they use. With `premium.verify-without-proxy: true`, an offline player whose name belongs to a premium account sees "Invalid session" or an explanation the first time and joins again within three minutes. After registering, the next joins from the same address go straight to `+Name`.
- Read *What was really tested* above before you use it on a big server.

---

## Install — Fabric, NeoForge and Forge

Put the file for your Minecraft version in `mods/` on the **server** and restart. Players do not need it, and Fabric API is not needed.

- The configuration and the accounts are in `config/veylock/`.
- `server.properties`: `online-mode=false`. Premium players are still verified by Mojang and join by themselves; the mod decides it for each player.
- **26.1 and newer, 1.21.11:** players log in with the login window before the world loads. Older clients that connect through ViaVersion cannot show it and are asked to update. Bedrock and premium players do not need it.
- **1.21.4 and older:** offline players wait in an empty place that exists only for them. Their player, items and position are not loaded until the password is right, so nothing of the world can be seen or touched. They log in with `/register` and `/login`.
- Admin commands are for operators, or for everybody with the permission when LuckPerms is installed. Veylock looks at who really typed a command: `/execute as`, command blocks and functions cannot borrow the rights of an admin.
- Not in the mod: PlaceholderAPI, the Paper event and the pause-menu links. `VeylockApi` works.

---

## Updating

From 1.0.0 or 1.1.0:

1. Replace the jar and restart. `config.yml` is updated by itself: your values are kept, new options are added, and the old file is saved as `config.yml.v2.bak`.
2. New texts are added to your message files by falling back to English, so nothing has to be translated at once.
3. Behind Velocity, update the proxy and the servers. Old and new versions can talk to each other while you do it.
4. Back up `data/secret.key` together with the accounts. It encrypts the two-factor keys. Proxies that share one database need the same file.

---

## The offline prefix

```yaml
names:
  offline-prefix:
    enabled: true
    prefix: "+"
```

- Allowed characters: `+`, `-` and `.` (1 to 3 of them). Keep it different from Floodgate's `username-prefix` (Floodgate uses `.` by default); the console warns you if they are the same.
- Minecraft names are at most 16 characters, so with `+` offline names can be up to 15.
- Existing offline accounts move under the prefix on their next login. UUID, password and data are kept, and the player is told about it.
- A premium player who types `/cracked` becomes `+Name` (same UUID and items).
- **Moving an offline account into premium:** join from an offline launcher, log in to `+Name`, type `/premium`, then rejoin with the premium account. The UUID and items are kept. If that player already has a separate premium account here, `/premium` warns first, and that account is set aside instead of deleted. An admin can restore it with `/veylock rename #<id> <name>` (the id is in the console and in the admin notification).

**Example — the real `Ali` is premium:**

| Who joins | Result |
|---|---|
| The real premium `Ali` | Verified by Mojang, joins as `Ali`. |
| An offline player typing `Ali`, `ali` or `ALI` | Joins as `+Ali`, a different account. Never as `Ali`. |
| An offline player faking Ali's real UUID | Sent to Mojang, fails (no account token). A rejoin within `second-attempt-seconds` continues as `+Ali`. |
| `AIi` or `A1i` (look-alike) | Refused while `names.block-lookalikes: true`. |
| A Bedrock player | `.Ali` (Floodgate prefix), verified by Xbox Live. |

---

## Two-factor login

```yaml
two-factor:
  enabled: true
  issuer: "My Server"             # the name shown in the authenticator app
  trust-minutes: 720              # the same address is not asked again within this time (0 = always ask)
  ask-premium-and-bedrock: true
```

| Command | What it does |
|---|---|
| `/2fa` | Opens the menu (or shows the status in chat) |
| `/2fa setup` then `/2fa confirm <code>` | Uses an authenticator app |
| `/2fa discord` · `/2fa email` | Uses the linked Discord account or email |
| `/2fa off [app\|discord\|email] <code>` | Turns it off |
| `/2fa codes <code>` | New recovery codes |

- When the app is on, changes need a code from it or a recovery code. The password alone is not enough.
- Players with the permission `veylock.2fa.required` must turn it on before they can play. Give it to your staff.
- An admin can remove it for somebody who lost everything: `/veylock 2fa <name> off`.
- The keys are stored encrypted, the recovery codes only as fingerprints.

---

## Email setup

```yaml
email:
  enabled: true
  smtp:
    host: "smtp.gmail.com"
    port: 587
    security: STARTTLS      # STARTTLS (587) | SSL (465) | NONE (local relay only)
    username: "you@gmail.com"
    password: "your app password"
  from-address: "you@gmail.com"
  from-name: "My Server"
  server-name: "My Server"
```

- Gmail: turn on 2-step verification and create an **app password**. Your normal password will not work.
- Codes expire after `code-minutes`, allow 5 tries and are rate limited per player, per address and per IP.
- `/veylock reload` applies the changes.

| Command | What it does |
|---|---|
| `/email add <address>` | Sends a code to the address |
| `/email verify <code>` | Proves the address and links it |
| `/email show` | Shows the linked address (masked) |
| `/email remove <password>` | Unlinks it. Needed before linking a different address |
| `/email recover` | Not logged in: sends a recovery code |
| `/email reset <code> <new password> <new password>` | Sets a new password and logs in |

---

## Discord setup

1. Open <https://discord.com/developers/applications>, create an application, open **Bot**, and copy the token.
2. Invite the bot with the `bot` and `applications.commands` scopes. It needs no permissions and no privileged intents.
3. Configure it:

```yaml
discord:
  enabled: true
  bot-token: "your bot token"
  guild-id: "your Discord server id"   # empty = global commands (can take a while to appear)
  max-accounts-per-discord: 1
```

4. `/veylock reload`.

In game, `/discord link` shows an 8-character code. In Discord, `/link <code>` links the account. Replies are private (only the player sees them) and never ping anyone. `/discord unlink` in game or `/unlink` in Discord removes the link.

Keep the bot token secret. If it leaks, reset it in the Developer Portal.

---

## Commands

| Command | Aliases | Description |
|---|---|---|
| `/register <password> <password>` | `/reg` | Create your account |
| `/login <password>` | `/l`, `/log` | Log in |
| `/changepassword <old> <new>` | `/changepass` | Change your password |
| `/logout` | | Log out |
| `/account` | | Opens the account menu |
| `/2fa …` | `/twofactor` | See *Two-factor login* |
| `/unregister <password>` | | Delete your account |
| `/premium` then `/premium confirm` | | Switch to premium auto-login (keeps your data) |
| `/cracked <password> <password>` | | Switch a premium account to password login |
| `/email …` | | See *Email setup* |
| `/discord link · unlink · status` | | Link or unlink Discord |
| `/veylock …` | `/vlock` | Admin commands (below). Without permission it shows the credits |

**Admin commands:**

| Command | Description |
|---|---|
| `/veylock info <name\|uuid>` | Account details |
| `/veylock lookup <name>` | Is the name premium? |
| `/veylock stats` | Statistics |
| `/veylock register <name> <password>` | Create an account for a player |
| `/veylock setpassword <name> <password>` | Change a password |
| `/veylock unregister <name>` | Delete an account |
| `/veylock forcelogin <player>` | Log a player in |
| `/veylock setpremium <name>` · `setcracked <name>` | Change the account type |
| `/veylock rename <name> <new>` · `release <name>` | Rename, or free a name |
| `/veylock unlock <name>` | Remove a wrong-password lock |
| `/veylock alts <name\|address>` | Accounts that share an address |
| `/veylock 2fa <name> [off]` | Show or remove two-factor login |
| `/veylock email <name> [address\|none]` | Show or set the email |
| `/veylock discord <name> [unlink]` | Show or remove the Discord link |
| `/veylock import authme\|fastlogin\|nlogin sqlite\|mysql …` | Import accounts |
| `/veylock reload` · `about` | Reload the config · credits |

---

## Permissions

| Permission | Default | Gives |
|---|---|---|
| `veylock.admin` | op | Every admin command and the notifications (all children below) |
| `veylock.notify` | op | In-game admin notifications |
| `veylock.admin.<command>` | op | One admin command, e.g. `veylock.admin.info`, `veylock.admin.unlock` |
| `veylock.command.*` | everyone | Every player command |
| `veylock.command.<command>` | everyone | One player command, e.g. `veylock.command.discord` |
| `veylock.2fa.required` | nobody | These players must turn on two-factor login before they can play |

Admin command nodes: `info`, `lookup`, `stats`, `register`, `setpassword`, `unregister`, `forcelogin`, `setpremium`, `setcracked`, `rename`, `release`, `unlock`, `alts`, `2fa`, `email`, `discord`, `import`, `reload`.
Player command nodes: `login`, `register`, `changepassword`, `logout`, `unregister`, `premium`, `cracked`, `email`, `discord`, `2fa`, `account`.

**LuckPerms examples:**

```
/lp group admin permission set veylock.admin true
/lp group helper permission set veylock.admin.info true
/lp group helper permission set veylock.admin.unlock true
/lp group helper permission set veylock.notify true
/lp group default permission set veylock.command.discord false
/lp group staff permission set veylock.2fa.required true
```

Notifications go to players with `veylock.notify`: lockouts, refused look-alike names, moved or released names, failed premium checks, password resets by email and (off by default) new registrations. Each one can be turned off in `notifications:`.

On Velocity, player commands are allowed unless a permission plugin sets them to `false`.

---

## Moving from AuthMe, FastLogin or nLogin

AuthMe hashes `SHA256` (default), `BCRYPT`, `PBKDF2`, `PBKDF2_DJANGO`, `SHA512`, `SHA1` and `MD5` are supported. Each one is upgraded to BCrypt on the player's first successful login. Linked AuthMe emails are imported too.

```
/veylock import authme sqlite                          (reads plugins/AuthMe/authme.db)
/veylock import authme mysql <host> <port> <db> <user> <password> <table>
/veylock import fastlogin sqlite                       (marks premium accounts)
/veylock import nlogin sqlite                          (reads plugins/nLogin/nlogin.db)
```

Importing never overwrites an existing account. On Velocity, copy the database file into `plugins/veylock/` first.

---

## Developers

```java
VeylockApi api = VeylockApi.get();                        // null until Veylock is enabled
boolean loggedIn = api.isAuthenticated(uuid);
Optional<AccountType> type = api.getAccountType(uuid);    // PREMIUM, CRACKED, BEDROCK
Optional<LoginMethod> how = api.getLoginMethod(uuid);
api.getLinkedDiscordId(uuid).thenAccept(id -> { });       // Optional<String>
api.hasVerifiedEmail(uuid).thenAccept(has -> { });
```

**Paper and Spigot event:** `com.unknownofc.veylock.paper.api.VeylockLoginEvent` fires when a player has finished logging in. Use it instead of `PlayerJoinEvent` for anything that must only happen to logged-in players (kits, teleports, welcome messages).

**PlaceholderAPI:** `%veylock_authenticated%`, `%veylock_type%`, `%veylock_premium%`, `%veylock_bedrock%`, `%veylock_method%`

---

## Translations

All messages are in `plugins/Veylock/messages_en.yml`. To translate, copy it to `messages_<code>.yml` (for example `messages_es.yml`), translate it, and set `language: es` in `config.yml`. With `language: auto`, each player gets the file that matches their client language. Missing keys fall back to English.

---

## Troubleshooting

| Message | Cause and fix |
|---|---|
| `did not answer Veylock` (Velocity console) | That server has no Veylock plugin. Install it there, or set `proxy.auth-servers` (always needed for Fabric, NeoForge and Forge servers when players use clients older than 1.21.6) |
| `kick-proxy-timeout` (Paper) | `backend.proxy-secret` is empty or does not match `proxy-secret.txt` |
| `verify-without-proxy could not start` | This server version is not compatible with the add-on. It stays off and premium players use a password. Use Velocity instead |
| `kick-premium-unverified` | The player did not prove the account, or another plugin delays login packets (FastLogin, ProtocolLib) |
| `kick-gate-missing` | The connection started before the server finished starting. Rejoin |
| `this file is for Minecraft 1.8 to 1.18.2` | Wrong file. See *Which file do I need?* |
| `[packet guard] …` | Another plugin changed the network code. Everybody can log in except operators with a password, who are refused for safety. Operators with a premium account are not affected |
| `this server does not use Spigot's names` | Hybrids of plugins and mods (Mohist, Magma, Arclight) are not supported |
| "Invalid session" with an offline launcher | The name belongs to a premium account and the client is old. Join again within three minutes |
| The offline prefix and Floodgate's prefix are the same | Change `names.offline-prefix.prefix` or Floodgate's `username-prefix` |
| Emails are not sent | Check host, port and `security`, use an app password, and look at the console for the SMTP error |
| `/link` does not appear in Discord | Set `guild-id`, check the token, and invite the bot with `applications.commands` |

---

## Building from source

Only a JDK and a Linux shell are needed (on Windows: WSL). No Maven or Gradle:

```bash
bash build.sh               # build/libs/Veylock-1.2.0.jar (JDK 17 or newer)
bash test.sh                # every test suite
bash legacy/build.sh        # build/libs/Veylock-legacy-1.2.0.jar (JDK 21)
bash legacy/test.sh         # its tests, with the libraries of 1.8.8, 1.12.2 and 1.16.5
bash mods/build.sh          # every mod (JDK 25 for 26.x, JDK 21 for the others)
bash mods/build.sh 1.21.1   # one of them
```

`build.sh` works offline. The other scripts download what they need into `.cache` and check it (set `MAVEN_CENTRAL` to use a mirror of Maven Central): the official server and its name tables from Mojang, the name tables of Fabric and Forge, tiny-remapper, Mixin, SnakeYAML, JvmDowngrader and the Spigot API. By downloading the Minecraft server you accept the [Minecraft EULA](https://aka.ms/MinecraftEULA). None of it ends up in a jar except the two libraries listed in [`licenses/THIRD-PARTY.md`](licenses/THIRD-PARTY.md).

`test.sh` needs a few jars that are not part of this repository. Download them from Maven Central into a `test-libs` folder (or point `TEST_LIBS` to another folder):

- Netty 4.1: `netty-common`, `netty-buffer`, `netty-resolver`, `netty-transport`
- `snakeyaml` 2.x
- `slf4j-api` 2.x
- `sqlite-jdbc` (or pass its path as `SQLITE_JAR`)

**Project layout**

| Path | Contents |
|---|---|
| `src/main/java/.../core` | Platform-independent logic: accounts, storage, Mojang, email, Discord |
| `src/main/java/.../common` | Commands, texts and runtime shared by every platform |
| `src/main/java/.../bukkit` | Premium gate, packet guard and join check shared by both Paper plugins |
| `src/main/java/.../paper` | Plugin for Paper, Purpur and Folia 1.19.2 and newer, login window |
| `src/main/java/.../velocity` | Velocity plugin |
| `src/main/java/.../api` | Public developer API |
| `legacy` | Plugin for Minecraft 1.8 to 1.18.2 |
| `mods` | Mod for Fabric, NeoForge and Forge. `src/main` is shared, the other folders belong to some versions |
| `java8` | Replacements for two classes in the files for Java 8 |
| `tools` | Helpers of the build scripts |
| `src/main/resources` | `plugin.yml`, `velocity-plugin.json`, `config.yml`, `messages_en.yml` |
| `src/test/java` | Tests (plain Java, no framework) |
| `stubs/src` | Compile-only declarations of the Paper, Velocity, Adventure, Netty and other APIs |

The files in `stubs/` only contain the declarations Veylock compiles against. They were checked against the real sources of Paper 26.1.2, 26.2, 26.3 and 26.4, Velocity 4.4, Adventure 4.26.1 and 5.2.0, and Netty 4.1 and 4.2. They belong to their original projects, stay under those projects' licenses, and are never put in the plugin jar.

---

## Contributing

Bug reports, ideas and pull requests are welcome.

- Open an issue with your server software and version, the Veylock version, and the console error if there is one.
- For pull requests, keep the code style of the project, run `bash build.sh` (it compiles with all warnings treated as errors) and `bash test.sh`, and add a test for the change when you can.

## Security

Please do **not** report security problems in a public issue. Contact me privately through <https://unknownofc.com/> so the problem can be fixed before it is made public.

---

## License

Veylock is free software, released under the **GNU General Public License v3.0** (`GPL-3.0-only`). See [`LICENSE`](LICENSE).

The mods and the edition for old versions contain two small libraries with their own free licenses: [`licenses/THIRD-PARTY.md`](licenses/THIRD-PARTY.md).

You may use, study, change and share it. If you share a changed version, it must also be released under GPL-3.0 with its source code.

**Additional term (GPL-3.0 section 7(b)):** the author attribution "unknown (https://unknownofc.com/)" shown by `/veylock about` and in the startup message must be kept in every copy and modified version.

## Credits

Made by **unknown**: <https://unknownofc.com/>

Built with AI assistance.
