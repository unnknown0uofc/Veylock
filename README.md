# Veylock

![Minecraft](https://img.shields.io/badge/Minecraft-26.1.2%20%E2%80%93%2026.4-62B47A)
![Platforms](https://img.shields.io/badge/platform-Paper%20%7C%20Velocity-blue)
![Java](https://img.shields.io/badge/Java-21%2B-orange)
![License](https://img.shields.io/badge/license-GPL--3.0-informational)

Premium, offline and Bedrock authentication for **Paper** and **Velocity**, Minecraft **26.1.2 · 26.2 · 26.3 · 26.4**.

Made by **unknown**: <https://unknownofc.com/>

| Player | What happens |
|---|---|
| **Premium** (Mojang account) | Verified by Mojang and joins with the real name and skin. No `/login`. |
| **Offline** (cracked launcher) | Joins as `+Name`, then `/register` once and `/login` after that. |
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

The same jar works on Velocity, on Paper behind Velocity, and on a single Paper server.

---

## Features

- **Offline name prefix.** A premium `Steve` and an offline `Steve` can both play. The offline one is `+Steve`, with its own account, UUID, inventory and permissions, and everyone can see who is who. The prefix can be changed.
- **UUIDs that never change.** Each account gets one UUID forever. Mojang name changes, `/premium`, `/cracked` and renames keep the same account and data. Two accounts can never share a UUID.
- **Name protection.** A premium name can only be used by its owner. New offline names that look like an existing one in Minecraft's font (`AIi`, `A1i`, `Al1` for `Ali`) are refused.
- **Email linking.** Offline players link an email and prove it is theirs with a 6-digit code. A forgotten password can then be reset by email.
- **Discord linking.** A built-in bot adds the `/link` and `/unlink` slash commands. No other plugin is needed.
- **Permissions for everything**, ready for LuckPerms, plus in-game notifications for admins.
- **Storage:** FILE (built in, no setup), SQLite, MySQL or MariaDB.
- **Import** from AuthMe and FastLogin. Old passwords keep working.
- **Developer API**, a Paper login event and PlaceholderAPI placeholders.
- **Light on the server.** Nothing runs on the main thread. Password hashing uses a small, capped thread pool. Mojang lookups are cached.
- **Fail-closed.** If something breaks, players are refused instead of being let in unverified.
- **One jar** for Velocity, Paper behind Velocity, and a single Paper server.

---

## Requirements

- **Paper** 26.1.2, 26.2, 26.3 or 26.4 (Java 25, as Paper requires), and/or **Velocity**. The jar was built and checked against the Velocity 4.4 API.
- Optional: **Geyser + Floodgate** (Bedrock), **PlaceholderAPI**, **LuckPerms** or any other permissions plugin.
- Do not run it together with AuthMe, FastLogin, nLogin, LibreLogin or another login plugin. Veylock replaces them; use `/veylock import` to move their accounts.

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

- Put `Veylock-1.0.0.jar` in Velocity's `plugins/` folder (with Geyser-Velocity and Floodgate-Velocity if you want Bedrock; Geyser `auth-type: floodgate`).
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

- Put the **same** `Veylock-1.0.0.jar` in `plugins/`. It detects backend mode by itself.
- In `plugins/Veylock/config.yml`, paste the content of `proxy-secret.txt`:

```yaml
backend:
  proxy-secret: "paste it here"
```

- Block the Paper ports from the internet with a firewall so players can only join through Velocity.

**Optional login (limbo) server.** To keep players who are not logged in away from your real servers:

```yaml
proxy:
  auth-servers: ["auth"]
  after-login-server: "lobby"
```

---

## Install — a single Paper server (no proxy)

Put the jar in `plugins/` and restart. This works out of the box:

- Offline `/register` and `/login`, sessions and every protection
- Bedrock players (Geyser-Spigot and Floodgate as plugins on the same server)
- Permanent UUIDs, the offline prefix, email and Discord

**Premium auto-login without Velocity (optional):** set `premium.verify-without-proxy: true` and restart. It needs `online-mode=false` in `server.properties` and `bungeecord: false` in `spigot.yml`. The console then prints `Premium auto-login without proxy is ON`, or the exact reason it stayed off. While it is off, premium players simply use a password, and nothing is left open.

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
| `/email reset <code> <new password>` | Sets a new password and logs in |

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
| `/veylock setpassword <name> <password>` | Change a password |
| `/veylock unregister <name>` | Delete an account |
| `/veylock forcelogin <player>` | Log a player in |
| `/veylock setpremium <name>` · `setcracked <name>` | Change the account type |
| `/veylock rename <name> <new>` · `release <name>` | Rename, or free a name |
| `/veylock unlock <name>` | Remove a wrong-password lock |
| `/veylock email <name> [address\|none]` | Show or set the email |
| `/veylock discord <name> [unlink]` | Show or remove the Discord link |
| `/veylock import authme\|fastlogin sqlite\|mysql …` | Import accounts |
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

Admin command nodes: `info`, `lookup`, `stats`, `setpassword`, `unregister`, `forcelogin`, `setpremium`, `setcracked`, `rename`, `release`, `unlock`, `email`, `discord`, `import`, `reload`.
Player command nodes: `login`, `register`, `changepassword`, `logout`, `unregister`, `premium`, `cracked`, `email`, `discord`.

**LuckPerms examples:**

```
/lp group admin permission set veylock.admin true
/lp group helper permission set veylock.admin.info true
/lp group helper permission set veylock.admin.unlock true
/lp group helper permission set veylock.notify true
/lp group default permission set veylock.command.discord false
```

Notifications go to players with `veylock.notify`: lockouts, refused look-alike names, moved or released names, failed premium checks, password resets by email and (off by default) new registrations. Each one can be turned off in `notifications:`.

On Velocity, player commands are allowed unless a permission plugin sets them to `false`.

---

## Moving from AuthMe or FastLogin

AuthMe hashes `SHA256` (default), `BCRYPT`, `PBKDF2`, `PBKDF2_DJANGO`, `SHA512`, `SHA1` and `MD5` are supported. Each one is upgraded to BCrypt on the player's first successful login. Linked AuthMe emails are imported too.

```
/veylock import authme sqlite                          (reads plugins/AuthMe/authme.db)
/veylock import authme mysql <host> <port> <db> <user> <password> <table>
/veylock import fastlogin sqlite                       (marks premium accounts)
```

Importing never overwrites an existing account. On Velocity, copy `authme.db` into `plugins/veylock/` first.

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

**Paper event:** `com.unknownofc.veylock.paper.api.VeylockLoginEvent` fires when a player has finished logging in. Use it instead of `PlayerJoinEvent` for anything that must only happen to logged-in players (kits, teleports, welcome messages).

**PlaceholderAPI:** `%veylock_authenticated%`, `%veylock_type%`, `%veylock_premium%`, `%veylock_bedrock%`, `%veylock_method%`

---

## Translations

All messages are in `plugins/Veylock/messages_en.yml`. To translate, copy it to `messages_<code>.yml` (for example `messages_es.yml`), translate it, and set `language: es` in `config.yml`. With `language: auto`, each player gets the file that matches their client language. Missing keys fall back to English.

---

## Troubleshooting

| Message | Cause and fix |
|---|---|
| `did not answer Veylock` (Velocity console) | A backend has no Veylock, or `proxy-secret` is different |
| `kick-proxy-timeout` (Paper) | `backend.proxy-secret` is empty or does not match `proxy-secret.txt` |
| `verify-without-proxy could not start` | This server version is not compatible with the add-on. It stays off and premium players use a password. Use Velocity instead |
| `kick-premium-unverified` | The player did not prove the account, or another plugin delays login packets (FastLogin, ProtocolLib) |
| `kick-gate-missing` | The connection started before the server finished starting. Rejoin |
| The offline prefix and Floodgate's prefix are the same | Change `names.offline-prefix.prefix` or Floodgate's `username-prefix` |
| Emails are not sent | Check host, port and `security`, use an app password, and look at the console for the SMTP error |
| `/link` does not appear in Discord | Set `guild-id`, check the token, and invite the bot with `applications.commands` |

---

## Building from source

Only a JDK 21 or newer is needed. No Maven or Gradle:

```bash
./build.sh        # creates build/libs/Veylock-1.0.0.jar
./test.sh         # runs every test suite
```

The tests need a few jars that are not part of this repository. Download them from Maven Central into a `test-libs` folder (or point `TEST_LIBS` to another folder):

- Netty 4.1: `netty-common`, `netty-buffer`, `netty-resolver`, `netty-transport`
- `snakeyaml` 2.x
- `slf4j-api` 2.x
- `sqlite-jdbc` (or pass its path as `SQLITE_JAR`)

**Project layout**

| Path | Contents |
|---|---|
| `src/main/java/.../core` | Platform-independent logic: accounts, storage, Mojang, email, Discord |
| `src/main/java/.../common` | Commands and runtime shared by Paper and Velocity |
| `src/main/java/.../paper` | Paper plugin, login screen, premium gate |
| `src/main/java/.../velocity` | Velocity plugin |
| `src/main/java/.../api` | Public developer API |
| `src/main/resources` | `plugin.yml`, `velocity-plugin.json`, `config.yml`, `messages_en.yml` |
| `src/test/java` | Tests (plain Java, no framework) |
| `stubs/src` | Compile-only declarations of the Paper, Velocity, Adventure, Netty and other APIs |

The files in `stubs/` only contain the declarations Veylock compiles against. They were checked against the real sources of Paper 26.1.2, 26.2, 26.3 and 26.4, Velocity 4.4, Adventure 4.26.1 and 5.2.0, and Netty 4.1 and 4.2. They belong to their original projects, stay under those projects' licenses, and are never put in the plugin jar.

---

## Contributing

Bug reports, ideas and pull requests are welcome.

- Open an issue with your server software and version, the Veylock version, and the console error if there is one.
- For pull requests, keep the code style of the project, run `./build.sh` (it compiles with all warnings treated as errors) and `./test.sh`, and add a test for the change when you can.

## Security

Please do **not** report security problems in a public issue. Contact me privately through <https://unknownofc.com/> so the problem can be fixed before it is made public.

---

## License

Veylock is free software, released under the **GNU General Public License v3.0** (`GPL-3.0-only`). See [`LICENSE`](LICENSE).

You may use, study, change and share it. If you share a changed version, it must also be released under GPL-3.0 with its source code.

**Additional term (GPL-3.0 section 7(b)):** the author attribution "unknown (https://unknownofc.com/)" shown by `/veylock about` and in the startup message must be kept in every copy and modified version.

## Credits

Made by **unknown**: <https://unknownofc.com/>

Built with AI assistance.
