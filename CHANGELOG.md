# DyHomes 1.4.0

DyHomes 1.4.0 supports Minecraft 26.4 and 26.4.1 and adds six features, all off by default. It also fixes 15 bugs and moves more work off the server thread. The JAR runs on Minecraft 1.20 to 26.4.1, and on Folia builds up to 26.3. Homes, warps, settings and edited messages from 1.3.0 are kept.

## Added

- **Protection after a teleport.** `teleport.invulnerable-seconds` (0, off) stops damage for that many seconds after a player arrives with `/home`, `/warp`, `/spawn`, `/back`, `/phome` or `/tpa`. An attack of their own ends it. The void and `/kill` still work.
- **Warp signs.** With `warps.signs: true`, a sign with `[Warp]` on the first line and a warp name on the second works like `/warp <name>` on a right click. Permission, price, cooldown, warmup and safety check apply as usual. Writing one needs the new permission `dyhomes.warpsign` (operators); players who have it edit the sign by sneaking.
- **Pages for long lists.** `lists.page-size` (0, off) sets how many names `/homes`, `/phomes` and `/warps` show per page. `/homes 2`, `/phomes <player> 2` and `/warps <category> 2` open a page, and the arrows below the list are clickable. The console still gets every name.
- **Move confirmation.** With `homes.overwrite-confirm: true`, `/sethome <name>` asks before it moves a home that already exists. It moves after a click on **[Move]** or `/sethome <name> confirm`. Off by default.
- **Home limits per world.** `homes.world-limits` (empty) sets the most homes a player may have in a world, for example `world_nether: 1`. The total limit still applies, and `dyhomes.bypass.worlds` skips the world limits.
- **`/back` after leaving.** With `back.keep-after-quit: true`, the `/back` position is saved when a player leaves or the server stops, one small file per player in `back/`. Off by default.

## Changed

- **New blocks in the safety check.** Sulfur spikes (Minecraft 26.2) and icicles (26.4) count as hazards. Brittle ice (26.4) breaks under a player, so the blocks below it decide whether a destination is safe.
- **File contents are built in the background.** Until now the text of a data file was built on the server thread, and only the write ran in the background. In a test with 5000 public homes, opening a home took 35 ms of server thread time before and 0.15 ms now. Changing a language with 5000 stored players went from about 30 ms to under 0.01 ms.
- **At most two file tasks at a time.** An import of thousands of players used to start up to one thread per player.
- **Tab completion no longer searches every player who ever joined.** For `/home <player>:`, only online players and the server's name cache are used.
- **Safer writes.** In the background, a new file is flushed to the disk before it replaces the old one, so a power cut leaves the old or the new file.
- **`/sethome` suggests your home names** with tab completion, and the `/setwarp` hint shows the category.
- **A particle that needs a colour or a block** (such as `dust`) is reported in the console when the settings load, and none is shown.

## Fixed

- **Homes could be lost when a file could not be written.** After a full disk or a locked file, the change was dropped and was gone once the player left. It now stays in memory and is written again every minute, on the next change and when the server stops. `/dyhomes reload` also keeps such a change.
- **Homes on low blocks were refused.** The safety check called homes on soul sand, mud, honey, layers of snow and the lower half of stairs blocked. It now uses the shape a player really stands on.
- **Paper's re-configuration API stayed off.** Paper logged that DyHomes listens to `PlayerLoginEvent`, which turns that API off for every plugin. DyHomes no longer uses the event. Homes read for a login that was refused or never finishes are dropped after about five minutes.
- **The update check found nothing on Paper 26.x.** It asked Modrinth for a game version with Paper's build number in it, such as `26.4.1.build.90`.
- **Combat during the warmup did not count.** A waiting player could attack someone and still teleport. Combat and blocked worlds are now checked again when the warmup ends.
- **Respawning in an unsafe home.** With `spawn.respawn-at-home`, a home in lava killed the player again after every respawn. An unsafe home is now skipped.
- **`/tpatoggle` with EssentialsX.** The command was passed on under a name EssentialsX does not have. It now reaches `/tptoggle`.
- **Cancelled deaths.** A death that another plugin cancelled still changed the `/back` position.
- **Refunds on Folia.** A player who left while a paid teleport failed did not get the money back.
- **Beds in another region on Folia.** Dying while the bed was in a chunk of another region could cause an error, and the player was not moved to the spawn.
- **Particle names.** `happy_villager`, which `config.yml` gives as an example, did not work before Minecraft 1.20.5, where the particle has another name. The names from before and after 1.20.5 now work on every version.
- **Imports kept homes in memory.** Repeating an import left the homes of every offline player in memory until a restart.
- **Slow imports of public homes.** The list of public homes was rebuilt for every imported public home. It is now built once per import.
- **After `/reload`,** a player's `/tpatoggle` choice was ignored until they joined again, and their first `/home` read the disk on the server thread.
- **Reconnecting while still online** removed the homes that were read for the new connection, so the next `/home` read the disk on the server thread.

## Upgrading

Stop the server, replace `DyHomes-1.3.0.jar` with `DyHomes-1.4.0.jar` and start it again. New settings and messages are added. Message texts you edited stay as they are, and texts nobody edited follow the new wording. The new features stay off until you change `config.yml`.

Full changelog: https://dynastyplugins.com/dyhomes/versions/1.4.0
