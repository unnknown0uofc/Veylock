# Changelog

## 1.2.0

### Security (please update)

- **Commands before the login on Minecraft 1.19.x.** While a Paper 1.19 server was still loading the land around a joining player, commands of that player were already accepted, before Veylock had asked for the password. Someone using an operator's name could run a command in that moment. This affected 1.0.0 and 1.1.0, mostly with `lock.hide-location: false`. Now nothing a player sends reaches the server until the join has been decided, on every version. 1.20.1 and newer were tested and are not affected.
- **Behind Velocity, on a server without Veylock** (forgotten, or a Fabric or Forge server), somebody who was not logged in could move and drop items for a few seconds before the proxy disconnected them. The proxy now holds back everything they do until the server has locked them, and nothing reaches a server that does not answer.
- With `bungeecord: true` in `spigot.yml` a server cannot be sure about the address of a player. Automatic logins and remembered two-factor addresses are off there, and the console explains the firewall that such a server needs.

### New

- **Fabric, NeoForge and Forge**: Minecraft 1.16.5, 1.19.2, 1.20.1, 1.21.1, 1.21.4, 1.21.11 and 26.1 to 26.4.1. Offline players wait outside the world until they are logged in, so nothing of the server can be seen or touched before the password is right. Premium players are verified by Mojang and join by themselves.
- **Minecraft 1.8 to 1.18.2** for Paper, Purpur and Spigot, with its own file for Java 8 and newer. Premium auto-login without a proxy works there too.
- Offline players with an old client and the name of a premium account used to join twice every time. Now they go straight to their account after the first login from their usual address.
- When Mojang's check fails, the message explains how to join as an offline player instead of only "Failed to verify username".
- With Velocity's old forwarding (`bungeecord: true`), backend mode is detected by itself once `backend.proxy-secret` is set.

### Fixed

- Premium auto-login without a proxy refused real premium players on Paper 1.19.1 and 1.19.2 with "Protocol error".
- A `/login` typed in the very first moment after joining could get lost on Paper 1.19.x and 1.20.1.
- On Windows servers with Minecraft 1.20.1 or older, a player could freeze right after joining (no moving, no `/login`) and get "Timed out" 30 seconds later. This is a rare bug of Minecraft itself that also happens without Veylock, but it looks like a broken login. Veylock now wakes such a connection up again.

## 1.1.0

### Security (please update)

- **Operators were not fully protected before the login.** A modified client could join with the name of an operator who uses a password and, without knowing the password, edit loaded command blocks or change the game mode. Players who are not logged in yet can now only send the few packets that are needed to log in. Messages of client mods to other plugins (world editors, voice chat) are delivered after the login.
- Someone who waits for a login no longer sees where the real player's base is, not even when that player left the game on a horse or while dead. They wait at the world spawn, and the real player is back at the old place after the login.
- Wrong passwords are now counted when the attacker leaves before the kick, in `/changepassword`, `/unregister` and `/email remove`, and for a whole IPv6 home network. An attacker can no longer switch the limits of an address off by typing a few known names.
- `register.max-accounts-per-ip` stopped working after the third account. It is now enforced. Local addresses (LAN, tunnels on the same machine) are not limited.
- After an automatic login (`cracked.session-minutes`), changes to the account ask for the password first. New installations have automatic logins off; your own setting is kept when you update.
- A login is tied to its exact connection, on Paper and on Velocity.
- A player typing somebody's name can no longer disconnect that player before entering a password.
- Passwords in commands are hidden from the log on Velocity too, also with your own command names.

### New

- Support for Minecraft **1.19.2 to 26.4.1** on Paper, Purpur, **Folia** and Velocity (Java 17 or newer).
- **Login window** for clients with 1.21.6 or newer: register, log in, recover a password and do the second step before the world loads.
- **Two-factor login** (`/2fa`): authenticator app, Approve button on Discord, code by email, recovery codes, trusted addresses, and `veylock.2fa.required` for staff.
- **Account menu** (`/account`).
- `/veylock register`, `/veylock alts` and `/veylock 2fa`.
- Import from **nLogin**.
- Optional: password rules, check against public password leaks (haveibeenpwned.com, only 5 characters of a hash are sent), email domain rules, premium-only and offline-only domains.
- Actions after login or registration, links in the pause menu, "last login" notice, sounds, join message after the login.
- Velocity: return to the last server, a list of lobbies with least-players, window login on the proxy.
- A premium player whose game crashed can join again at once.
- LuckPerms accepts `+Name` in its commands.
- The configuration is updated by itself; your values stay and the old file is saved.
- Update check twice a day (`update-check`). It only reads the latest version number from GitHub. Nothing is downloaded.

### Fixed

- Clients older than 1.19.1 behind ViaVersion were treated as offline players even with a premium account.
- A player waiting for a login could block the name for the real owner. After 15 seconds a new connection replaces the waiting one.
- The hint shown to players without an account said "log in" instead of "register".

### Good to know

- Keep `data/secret.key` with your backups. Without it the two-factor keys cannot be read. Proxies that share a database need the same file.
- `/reload` and plugin managers: players have to join again after Veylock was reloaded, because nobody may stay without a login.
- Folia 1.21.8 and older: the waiting place is reached a moment after joining.
- Behind Velocity, a server shows the real place until the proxy has answered (normally a few milliseconds). Players with the login window never get that far.

## 1.0.0

- First release.
