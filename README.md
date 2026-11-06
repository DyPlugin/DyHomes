<p align="center"><img src="docs/images/logo.png" alt="DyHomes logo" width="128"></p>

# DyHomes — Homes, Warps and Spawn Made Simple

**Set your homes. Share your warps. Always find your way back.**

DyHomes is a command-based homes plugin for survival, SMP and economy servers. Players set homes and return to them, server owners create warps and a spawn, and everything stays light: no GUI, no database server, one JAR for every server build.

DyHomes combines named homes with rank limits, public homes, /back, warps, spawn handling, destination safety checks, DyClaim trust support, web-map markers and optional prices with a familiar command-based workflow. **Version 1.2.0** adds homes shared with one player, renaming and describing homes, warp categories with their own prices and permissions, per-world spawns, `/tpaall` and a request cooldown, and makes the plugin lighter on busy servers.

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

**Teleport requests.** `/tpa <player>` asks to go to a player and `/tpahere <player>` asks them to come to you; they answer with a click. The usual warmup, safety check, cooldown and price apply, and `/back` works afterwards. Administrators can ask everyone at once with `/tpaall`, and `tpa.request-cooldown` spaces out requests. With EssentialsX installed, its `/tpa` keeps working unless you set `tpa.enabled: true`.

**Never lost.** `/back` returns to where you last teleported from or died, with its own cooldown and price.

**Easy switch.** `/dyhomes import essentials` copies homes, warps and the spawn from EssentialsX, and `/dyhomes import huskhomes` copies homes (including public ones) and warps from a HuskHomes SQLite database. Nothing already in DyHomes is replaced, and the other plugin's files are only read.

**On your web map.** Warps, and optionally public homes, appear as markers on BlueMap, Dynmap and squaremap when one is installed.

**Five languages.** English, Turkish, German, Spanish and Russian, picked from the player's Minecraft language or their own choice. Turkish players also get Turkish commands such as `/ev`, `/evler` and `/evayarla`. Messages accept `&` colour codes everywhere and MiniMessage tags on Paper, Purpur and Folia.

---

## Choose your server build

| Server | JAR |
| --- | --- |
| Bukkit, Spigot, Paper, Purpur, Folia | `DyHomes-1.2.0.jar` |

Java 17 bytecode; use the Java runtime your server needs. Release listing: Minecraft 1.20.x through 26.x. The latest live checks (DyHomes 1.1.0) used Purpur 1.20.4, Folia 1.20.4, Paper 26.2 and Spigot 26.3; see the [verification record](docs/verification.md).

[Downloads](https://github.com/DyPlugin/DyHomes/releases/tag/1.2.0) · [Changelog](CHANGELOG.md)

## Commands

| Command | Turkish | Purpose |
|---|---|---|
| `/home [name]` | `/ev` | Teleport to a home; without a name, to `home` or your only home |
| `/home <name> force` | `/ev <ad> zorla` | Go even if the destination looks unsafe |
| `/homes` | `/evler` | List your homes; names are clickable |
| `/sethome [name]` | `/evayarla`, `/evkur` | Set a home where you stand, or move an existing one |
| `/delhome <name>` | `/evsil` | Delete a home |
| `/renamehome <old> <new>` | `/evadidegistir` | Rename a home |
| `/homedesc <home> [text]` | `/evaciklama` | Describe a home, shown in `/homes`; without text, remove it |
| `/homeinvite <player> <home>` | `/evdavet` | Share a home with one player |
| `/homeuninvite <player> <home>` | `/evdavetsil` | Stop sharing a home with a player |
| `/home <owner>:<home>` | `/ev <sahip>:<ev>` | Use a home shared with you |
| `/warp [name]` | `/warp` | Teleport to a warp; without a name, list the warps |
| `/warps [category]` | `/warplar [kategori]` | List the warps, or one category |
| `/spawn` | `/spawn` | Teleport to the spawn (of your world, with `spawn.per-world`) |
| `/back` | `/geri` | Return to where you last teleported from or died |
| `/tpa <player>` | `/tpa` | Ask to teleport to a player |
| `/tpahere <player>` | `/tpaburaya` | Ask a player to come to you |
| `/tpaccept [player]`, `/tpdeny [player]` | `/tpkabul`, `/tpreddet` | Answer a request |
| `/tpacancel`, `/tpatoggle` | `/tpaiptal`, `/tpakapat` | Withdraw your request, or turn incoming requests off or on |
| `/publichome <name>` | `/evpaylas` | Open one of your homes to everyone, or close it again |
| `/phome <player:home>` | `/acikev` | Visit a public home |
| `/phomes [player]` | `/acikevler` | List public homes; names are clickable |
| `/dyhomes language <auto/en/tr/de/es/ru>` | `/dyhomes dil` | Save your language |
| `/setwarp <name> [category]` | `/warpayarla <ad> [kategori]` | Create or move a warp, optionally in a category |
| `/delwarp <name>` | `/warpsil` | Delete a warp |
| `/setspawn` | `/spawnayarla` | Set the spawn (of this world, with `spawn.per-world`) where you stand |
| `/spawn <world>` | `/spawn <dünya>` | Teleport to another world's spawn |
| `/tpaall` | `/tpaherkes` | Ask every online player to come to you |
| `/homes <player>` | `/evler <oyuncu>` | List another player's homes |
| `/home <player>:<name>` | `/ev <oyuncu>:<ad>` | Visit another player's home |
| `/delhome <player>:<name>` | `/evsil <oyuncu>:<ad>` | Delete another player's home |
| `/dyhomes import essentials` | `/dyhomes aktar essentials` | Copy homes, warps and spawn from EssentialsX |
| `/dyhomes import huskhomes` | `/dyhomes aktar huskhomes` | Copy homes and warps from HuskHomes (SQLite) |
| `/dyhomes reload` | `/dyhomes yenile` | Validate and reload settings and messages |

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
| `dyhomes.bypass.worlds` | op | Set homes in `homes.disabled-worlds` |

## Teleports

Every home, warp and spawn teleport follows the same steps: cooldown, price check, DyClaim access (homes), destination safety, the cancellable `DyHomesTeleportEvent`, then a warmup of `warmup.seconds` (3 by default). Moving, taking damage or being teleported by something else cancels the warmup. The price is taken right before the teleport and refunded if it fails; the cooldown only starts after a successful teleport. Cooldowns and prices are set per kind: `cooldown.home`, `cooldown.warp`, `cooldown.spawn`, `cooldown.back` and `economy.prices.home`, `.warp`, `.spawn`, `.back`, `.sethome`. Visiting a public home counts as a home teleport.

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

Spawn: `/setspawn` stores the spawn and, with `spawn.set-world-spawn`, also moves the vanilla world spawn. New players go to it (`spawn.on-first-join`), and players without a bed or respawn anchor respawn there (`spawn.on-respawn`). Without `/setspawn`, `/spawn` uses the main world's spawn. With `spawn.per-world: true`, `/setspawn` sets the spawn of the world you stand in, and `/spawn` and respawning lead to the spawn of the player's world; worlds without one use the server spawn, which is the first spawn set.

## Placeholders

With PlaceholderAPI: `%dyhomes_count%`, `%dyhomes_limit%`, `%dyhomes_remaining%`, `%dyhomes_names%`, `%dyhomes_cooldown%`, `%dyhomes_cooldown_formatted%` and `%dyhomes_warps%`.

## For developers

`dev.dyhomes.api.DyHomesAPI` reads homes (also of offline players), warps, the spawn and a player's limit. `HomeSetEvent` and `HomeDeleteEvent` are cancellable and fire before a change; `DyHomesTeleportEvent` is cancellable and fires before the warmup. `WarpChangeEvent` and `HomePublicChangeEvent` report warps that were created, moved or deleted and homes that were opened or closed. `getPublicHomes()` lists public homes. `Home` also carries its description and invited players, and `Warp` its category, price and permission. Add `softdepend: [DyHomes]` and check `DyHomesAPI.isAvailable()` first.

## Data and upgrades

Homes are stored in `plugins/DyHomes/homes/<uuid>.yml`, one small file per player, read while the player logs in; warps in `warps.yml`, the spawn in `spawn.yml` and language choices in `players.yml`. `public-homes.yml` and `shared-homes.yml` list public and shared homes and are rebuilt from the homes files when missing. Every file is written atomically; `players.yml` and the two lists are written in the background. A file that cannot be read is never overwritten: its homes stay read-only and the console says which file to fix. Homes remember their world by UID and name, so a renamed world keeps its homes.

Missing settings and message keys are added on start and reload without touching your edits. An invalid setting rejects the reload and keeps the running settings. DyHomes checks Modrinth every six hours for a newer release and tells administrators; `updates.check: false` turns this off. Anonymous [bStats](https://bstats.org/plugin/bukkit/DyHomes/34939) statistics can be turned off with `metrics.enabled: false`.

## Build

```text
gradle clean build
```

Gradle 9.1 with Java 21 or 25. The JAR is `build/libs/DyHomes-1.2.0.jar`. Tests use JUnit and Mockito and are not part of the JAR.

## License

DyHomes Source-Available License 1.0, the same terms as DyClaim, DyRTP and DyDiscord: free to use and modify on any server, no paid distribution, and distributed versions must share their source. It is a custom source-available license, not an OSI-approved open-source license. See [LICENSE](LICENSE).

## Get started

1. Put `DyHomes-1.2.0.jar` in `plugins/` and start the server.
2. Stand where players should arrive and run `/setspawn`; create warps with `/setwarp <name>`.
3. Coming from EssentialsX or HuskHomes? Run `/dyhomes import essentials` or `/dyhomes import huskhomes` once.
4. Adjust `config.yml` (limits, warmup, cooldowns, prices) and run `/dyhomes reload`.

## Source and support

[Documentation](https://github.com/DyPlugin/DyHomes#readme) · [Report an issue](https://github.com/DyPlugin/DyHomes/issues) · [License](https://github.com/DyPlugin/DyHomes/blob/main/LICENSE)

**By Claww / DyPlugin.**
