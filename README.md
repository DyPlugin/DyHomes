<p align="center"><img src="docs/images/logo.png" alt="DyHomes logo" width="128"></p>

# DyHomes — Homes, Warps and Spawn Made Simple

**Set your homes. Share your warps. Always find your way back.**

DyHomes is a command-based homes plugin for survival, SMP and economy servers. Players set homes and return to them, server owners create warps and a spawn, and everything stays light: no GUI, no database server, one JAR for every server build.

DyHomes combines named homes with rank limits, public homes, /back, warps, spawn handling, destination safety checks, DyClaim trust support, web-map markers and optional prices with a familiar command-based workflow. **Version 1.3.0** adds `/tpauto`, combat blocking, worlds players cannot teleport out of, respawning at home, the spawn on every join and a delete confirmation, gives teleports a countdown with particles, and keeps every data write off the server thread.

## New in 1.3.0

- **`/tpauto`** accepts incoming teleport requests at once, for players who turn it on (`tpa.auto-accept`).
- **Combat blocking:** `combat.block-seconds` stops players from teleporting for a while after a fight (off by default).
- **Blocked worlds:** `teleport.blocked-worlds` lists worlds, such as an arena, players cannot teleport out of.
- **Respawn at home:** `spawn.respawn-at-home` brings players without a bed back to their home (off by default).
- **Spawn on every join:** `spawn.on-join` sends players to the spawn each time they join (off by default).
- **Delete confirmation:** `homes.delete-confirm` makes `/delhome` ask first (off by default).
- **Teleport countdown** in the action bar or as a title, with particles while waiting and on arrival.
- **Nicer lists and help:** home and warp lists show world, coordinates, price and category on hover; `/dyhomes help` has clickable pages.
- **Lighter:** homes, warps and spawn are written in the background, offline players' public and shared homes are read in the background, and messages and settings are looked up once.
- **Fixes:** `/back` after joining or respawning on Folia, and messages sent while a reload runs on Folia.

---

## Why DyHomes?

**Homes that respect claims.** With DyClaim 1.1.0 or later, setting a home inside someone else's claim needs that claim's `build` right, and using it needs the `teleport` right. Lose the trust and the home stays but can no longer be used; get it back and it works again.

**Safe arrivals.** Before each teleport DyHomes checks the destination: room to stand, no lava or fire, and ground within a short fall. Builds change after a home is set; an unsafe home is refused with a hint to add `force` if the player really wants to go.

**Ranks without a GUI.** `dyhomes.limit.<n>` sets how many homes a group may have (the highest wins, `dyhomes.limit.unlimited` removes the limit). `dyhomes.cooldown.<seconds>` sets their cooldown (the lowest wins).

**One JAR for every server.** Bukkit, Spigot, Paper, Purpur and Folia. On Folia, homes in other regions are checked and reached on the right region thread; on Paper and Folia teleports are asynchronous.

**Share a home.** `/publichome <name>` opens a home to everyone; others find it with `/phomes` and visit it with `/phome <player:home>`. The owner's DyClaim trust still applies, so a public home inside someone else's claim stays closed if the owner loses access.

**Share with one friend.** `/homeinvite <player> <home>` lets one player use a home with `/home <owner>:<home>`; `/homeuninvite` takes it back. As with public homes, the owner's DyClaim trust still decides.

**Homes your way.** `/renamehome <old> <new>` renames a home and keeps it public or shared; `/homedesc <home> <text>` adds a note shown when hovering over the home in `/homes`.

**Organised warps.** `/setwarp <name> <category>` sorts warps into categories; `/warps` shows them as clickable names and `/warps <category>` lists one. A warp in `warps.yml` can have its own `price` and `permission`.

**Teleport requests.** `/tpa <player>` asks to go to a player and `/tpahere <player>` asks them to come to you; they answer with a click, or accept everything at once with `/tpauto`. The usual warmup, safety check, cooldown and price apply, and `/back` works afterwards. Administrators can ask everyone at once with `/tpaall`, and `tpa.request-cooldown` spaces out requests. With EssentialsX installed, its `/tpa` keeps working unless you set `tpa.enabled: true`.

**Never lost.** `/back` returns to where you last teleported from or died, with its own cooldown and price.

**Fair fights.** `combat.block-seconds` keeps players from teleporting away right after a fight, and `teleport.blocked-worlds` keeps them in event or arena worlds until they leave the normal way.

**A clear countdown.** The seconds left before a teleport appear in the action bar or as a title, with particles while waiting and where the player arrives.

**Easy switch.** `/dyhomes import essentials` copies homes, warps and the spawn from EssentialsX, and `/dyhomes import huskhomes` copies homes (including public ones) and warps from a HuskHomes SQLite database. Nothing already in DyHomes is replaced, and the other plugin's files are only read.

**On your web map.** Warps, and optionally public homes, appear as markers on BlueMap, Dynmap and squaremap when one is installed.

**Five languages.** English, Turkish, German, Spanish and Russian, picked from the player's Minecraft language or their own choice. Messages accept `&` colour codes everywhere and MiniMessage tags on Paper, Purpur and Folia.

---

## Choose your server build

| Server | JAR |
| --- | --- |
| Bukkit, Spigot, Paper, Purpur, Folia | `DyHomes-1.3.0.jar` |

Java 17 bytecode; use the Java runtime your server needs. Release listing: Minecraft 1.20.x through 26.x. The latest live checks (DyHomes 1.1.0) used Purpur 1.20.4, Folia 1.20.4, Paper 26.2 and Spigot 26.3; see the [verification record](docs/verification.md).

[Downloads](https://github.com/DyPlugin/DyHomes/releases/tag/1.3.0) · [Changelog](CHANGELOG.md)

## Commands

| Command | Purpose |
|---|---|
| `/home [name]` | Teleport to a home; without a name, to `home` or your only home |
| `/home <name> force` | Go even if the destination looks unsafe |
| `/homes` | List your homes; names are clickable and show where each home is |
| `/sethome [name]` | Set a home where you stand, or move an existing one |
| `/delhome <name> [confirm]` | Delete a home; `confirm` is needed with `homes.delete-confirm` |
| `/renamehome <old> <new>` | Rename a home |
| `/homedesc <home> [text]` | Describe a home, shown in `/homes`; without text, remove it |
| `/homeinvite <player> <home>` | Share a home with one player |
| `/homeuninvite <player> <home>` | Stop sharing a home with a player |
| `/home <owner>:<home>` | Use a home shared with you |
| `/warp [name]` | Teleport to a warp; without a name, list the warps |
| `/warps [category]` | List the warps, or one category |
| `/spawn` | Teleport to the spawn (of your world, with `spawn.per-world`) |
| `/back` | Return to where you last teleported from or died |
| `/tpa <player>` | Ask to teleport to a player |
| `/tpahere <player>` | Ask a player to come to you |
| `/tpaccept [player]`, `/tpdeny [player]` | Answer a request |
| `/tpacancel`, `/tpatoggle` | Withdraw your request, or turn incoming requests off or on |
| `/tpauto` | Accept incoming requests automatically, or answer them yourself again |
| `/publichome <name>` | Open one of your homes to everyone, or close it again |
| `/phome <player:home>` | Visit a public home |
| `/phomes [player]` | List public homes; names are clickable |
| `/dyhomes help [page]` | Show the commands, ten per page |
| `/dyhomes language <auto/en/tr/de/es/ru>` | Save your language |
| `/setwarp <name> [category]` | Create or move a warp, optionally in a category |
| `/delwarp <name>` | Delete a warp |
| `/setspawn` | Set the spawn (of this world, with `spawn.per-world`) where you stand |
| `/spawn <world>` | Teleport to another world's spawn |
| `/tpaall` | Ask every online player to come to you |
| `/homes <player>` | List another player's homes |
| `/home <player>:<name>` | Visit another player's home |
| `/delhome <player>:<name>` | Delete another player's home |
| `/dyhomes import essentials` | Copy homes, warps and spawn from EssentialsX |
| `/dyhomes import huskhomes` | Copy homes and warps from HuskHomes (SQLite) |
| `/dyhomes reload` | Validate and reload settings and messages |

`/dyh` is short for `/dyhomes`, `/h` for `/home`. Home and warp names use letters of any alphabet, digits, `_` and `-`, up to 32 characters, and ignore case. With EssentialsX installed, plain `/home`, `/homes` and the other commands still reach DyHomes; `/dyhomes:home` always does.

## Permissions

| Permission | Default | Purpose |
|---|---|---|
| `dyhomes.home` | true | `/home`, `/homes` |
| `dyhomes.sethome` | true | `/sethome`, `/delhome`, `/renamehome`, `/homedesc` for your own homes |
| `dyhomes.homeinvite` | true | `/homeinvite`, `/homeuninvite` for your own homes |
| `dyhomes.warp` | true | `/warp`, `/warps` |
| `dyhomes.warp.<name>` | not set | One warp, when `warps.per-warp-permission` is on |
| `dyhomes.spawn` | true | `/spawn` |
| `dyhomes.spawn.world` | op | `/spawn <world>` |
| `dyhomes.back` | true | `/back` |
| `dyhomes.tpa`, `dyhomes.tpahere`, `dyhomes.tpatoggle` | true | Teleport requests |
| `dyhomes.tpauto` | true | `/tpauto` |
| `dyhomes.tpaall` | op | `/tpaall` |
| `dyhomes.publichome` | true | `/publichome` for your own homes |
| `dyhomes.phome` | true | `/phome`, `/phomes` |
| `dyhomes.bypass.public-limit` | op | Open any number of homes to everyone |
| `dyhomes.setwarp`, `dyhomes.delwarp` | op | Manage warps |
| `dyhomes.setspawn` | op | Set the spawn |
| `dyhomes.admin` | op | Reload, import, server language, update notices |
| `dyhomes.admin.others` | op | Other players' homes |
| `dyhomes.limit.<n>` | not set | Home limit; the highest wins |
| `dyhomes.limit.unlimited` | op | No home limit |
| `dyhomes.cooldown.<seconds>` | not set | Cooldown; the lowest wins |
| `dyhomes.bypass.cooldown`, `.warmup`, `.economy` | op | Skip cooldown (also `tpa.request-cooldown`), warmup or prices |
| `dyhomes.bypass.claims` | op | Set and use homes in any DyClaim claim |
| `dyhomes.bypass.worlds` | op | Set homes in `homes.disabled-worlds` and teleport out of `teleport.blocked-worlds` |
| `dyhomes.bypass.combat` | op | Teleport during a fight (`combat.block-seconds`) |
| `dyhomes.bypass.spawn-on-join` | false | Stay where you logged out with `spawn.on-join` |

## Teleports

Every home, warp and spawn teleport follows the same steps: blocked worlds (`teleport.blocked-worlds`), combat (`combat.block-seconds`), cooldown, price check, DyClaim access (homes), destination safety, the cancellable `DyHomesTeleportEvent`, then a warmup of `warmup.seconds` (3 by default). The seconds left are shown in the action bar (`feedback.warmup-action-bar`) or as a title (`feedback.warmup-title`), with particles while waiting and on arrival (`feedback.particles`). Moving, taking damage or being teleported by something else cancels the warmup. The price is taken right before the teleport and refunded if it fails; the cooldown only starts after a successful teleport. Cooldowns and prices are set per kind: `cooldown.home`, `cooldown.warp`, `cooldown.spawn`, `cooldown.back` and `economy.prices.home`, `.warp`, `.spawn`, `.back`, `.sethome`. Visiting a public home counts as a home teleport.

`/back` remembers the last place a player teleported from and where they died (`back.on-teleport`, `back.on-death`), skipping moves under four blocks and worlds in `back.disabled-worlds`. Positions are kept until the player leaves.

Public homes: `public-homes.enabled` and `public-homes.max-per-player` (3). Shared homes: `home-sharing.enabled` and `home-sharing.max-per-home` (10); a shared home also counts as a home teleport and follows its owner's DyClaim access. Renaming and descriptions: `homes.rename`, `homes.descriptions.enabled` and `homes.descriptions.max-length` (64).

Warps: `warps.categories` turns categories on, and `warps.custom-settings` applies a warp's own `price` and `permission` written in `warps.yml`, for example:

```yaml
warps:
  shop:
    name: Shop
    category: Market
    price: 25.0
    permission: server.vip
```

Run `/dyhomes reload` after editing the file.

Spawn: `/setspawn` stores the spawn and, with `spawn.set-world-spawn`, also moves the vanilla world spawn. New players go to it (`spawn.on-first-join`), and players without a bed or respawn anchor respawn there (`spawn.on-respawn`). With `spawn.on-join` every player goes to the spawn on each join, and with `spawn.respawn-at-home` players without a bed respawn at their home named `home` (or their only home) when their DyClaim access there allows it. Without `/setspawn`, `/spawn` uses the main world's spawn. With `spawn.per-world: true`, `/setspawn` sets the spawn of the world you stand in, and `/spawn` and respawning lead to the spawn of the player's world; worlds without one use the server spawn, which is the first spawn set.

## Placeholders

With PlaceholderAPI: `%dyhomes_count%`, `%dyhomes_limit%`, `%dyhomes_remaining%`, `%dyhomes_names%`, `%dyhomes_cooldown%`, `%dyhomes_cooldown_formatted%` and `%dyhomes_warps%`.

## For developers

`dev.dyhomes.api.DyHomesAPI` reads homes (also of offline players), warps, the spawn and a player's limit. `HomeSetEvent` and `HomeDeleteEvent` are cancellable and fire before a change; `DyHomesTeleportEvent` is cancellable and fires before the warmup. `WarpChangeEvent` and `HomePublicChangeEvent` report warps that were created, moved or deleted and homes that were opened or closed. `getPublicHomes()` lists public homes. `Home` also carries its description and invited players, and `Warp` its category, price and permission. Add `softdepend: [DyHomes]` and check `DyHomesAPI.isAvailable()` first.

## Data and upgrades

Homes are stored in `plugins/DyHomes/homes/<uuid>.yml`, one small file per player, read while the player logs in; warps in `warps.yml`, the spawn in `spawn.yml` and language choices in `players.yml`. `public-homes.yml` and `shared-homes.yml` list public and shared homes and are rebuilt from the homes files when missing. Every file is written atomically and in the background; quick changes in a row become one write, and everything still waiting is written when the server stops. A file that cannot be read is never overwritten: its homes stay read-only and the console says which file to fix. Homes remember their world by UID and name, so a renamed world keeps its homes.

Missing settings and message keys are added on start and reload without touching your edits. An invalid setting rejects the reload and keeps the running settings. DyHomes checks Modrinth every six hours for a newer release and tells administrators; `updates.check: false` turns this off. Anonymous [bStats](https://bstats.org/plugin/bukkit/DyHomes/34939) statistics can be turned off with `metrics.enabled: false`.

## Build

```text
gradle clean build
```

Gradle 9.1 with Java 21 or 25. The JAR is `build/libs/DyHomes-1.3.0.jar`. Tests use JUnit and Mockito and are not part of the JAR.

## License

DyHomes Source-Available License 1.0, the same terms as DyClaim, DyRTP and DyDiscord: free to use and modify on any server, no paid distribution, and distributed versions must share their source. It is a custom source-available license, not an OSI-approved open-source license. See [LICENSE](LICENSE).

## Get started

1. Put `DyHomes-1.3.0.jar` in `plugins/` and start the server.
2. Stand where players should arrive and run `/setspawn`; create warps with `/setwarp <name>`.
3. Coming from EssentialsX or HuskHomes? Run `/dyhomes import essentials` or `/dyhomes import huskhomes` once.
4. Adjust `config.yml` (limits, warmup, cooldowns, prices) and run `/dyhomes reload`.

## Source and support

[Documentation](https://github.com/DyPlugin/DyHomes#readme) · [Report an issue](https://github.com/DyPlugin/DyHomes/issues) · [License](https://github.com/DyPlugin/DyHomes/blob/main/LICENSE)

**By Claww / DyPlugin.**
