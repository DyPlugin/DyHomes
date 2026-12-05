# DyHomes 1.3.0

This release adds `/tpauto`, combat blocking, worlds players cannot teleport out of, respawning at home, the spawn on every join and a delete confirmation, gives teleports a countdown with particles, makes home and warp lists and the help nicer to use, fixes several bugs and keeps every data write off the server thread. Homes, warps, settings and translations from 1.2.0 are kept, and every new feature can be switched off in `config.yml`.

## Added

- **`/tpauto`** accepts every incoming teleport request at once; run it again to answer requests yourself. Off for each player until they turn it on, and saved across restarts. Setting: `tpa.auto-accept` (true) allows the command. Permission: `dyhomes.tpauto`, given to everyone by default.
- **Combat blocking.** `combat.block-seconds` (0, off) stops a player from teleporting for that many seconds after a fight; both the player who was hit and the attacker are blocked. `combat.players-only` (true) counts only damage from players and their arrows. Permission: `dyhomes.bypass.combat` (operators).
- **Worlds you cannot teleport out of.** `teleport.blocked-worlds` (empty) lists worlds, such as an arena, where `/home`, `/warp`, `/spawn`, `/back` and `/tpa` do not work. `dyhomes.bypass.worlds` skips it.
- **Respawn at home.** With `spawn.respawn-at-home: true`, players without a bed or respawn anchor respawn at their home named `home`, or their only home. Their DyClaim access there still applies; without a usable home they respawn as before. Off by default; works on Folia too.
- **Spawn on every join.** With `spawn.on-join: true` players go to the spawn of their world each time they join, not only the first time. Permission: `dyhomes.bypass.spawn-on-join` (not given by default) lets a player stay where they logged out. Off by default.
- **Delete confirmation.** With `homes.delete-confirm: true`, `/delhome <name>` asks first; the home is only deleted after a click on **[Delete]** or `/delhome <name> confirm`. Off by default.
- **Teleport countdown.** The seconds left of a warmup are shown in the action bar (`feedback.warmup-action-bar`, true) and, if wanted, as a title (`feedback.warmup-title`, false). Particles appear around the player while waiting and where they arrive (`feedback.particles.enabled`, `warmup: portal`, `arrival: reverse_portal`). `feedback.sounds.countdown` (empty) plays a sound every second.

## Changed

- **Nicer lists.** Hovering over a home in `/homes` now also shows its world and coordinates and whether it is public; hovering over a warp shows its world, coordinates, price and category.
- **Paged, clickable help.** `/dyhomes help [page]` shows ten commands per page with clickable previous and next buttons; clicking a command types it into the chat box. The console still gets the whole list.
- **Clearer teleport requests.** The **[Accept]** and **[Deny]** buttons say what they do when hovered.
- **Cleaner help texts** with the new commands; help texts that were never edited are replaced with the new wording.
- **No disk writes on the server thread.** Homes files, `warps.yml` and `spawn.yml` are now written in the background like the other files; quick changes in a row are merged into one write, and a file is always brought up to date before it is read again. Anything still waiting is written when the server stops.
- **No disk reads for public and shared homes.** Visiting the public or shared home of an offline player reads their homes file off the server thread.
- **Fewer lookups on every message and teleport.** Message texts and players' languages are looked up once instead of on every message; teleport, `/back` and sound settings are read once on start and reload instead of on every teleport; cooldowns use one small table per player.
- **Faster lists.** The warp list is sorted once per change instead of on every `/warps`, tab completion and map refresh, and the players a home is shared with are found without searching every invitation.
- **Lighter after a reload.** Online players' homes are read again in the background, so their next `/home` needs no disk read.

## Fixed

- **`/back` on Folia after joining or respawning.** When DyHomes moved a player to the spawn on joining or respawning, their next teleport was not remembered for `/back`, because Folia fires no teleport event for that move.
- **Messages during a reload on Folia.** A message sent on another thread while `/dyhomes reload` ran could fail; the message files are now replaced in one step.
- **Message files written in one piece.** Adding new message keys on start now writes the file atomically, like every other file.

## Upgrading

Stop the server, replace `DyHomes-1.2.0.jar` with `DyHomes-1.3.0.jar` and start it again. New settings and messages are added; nothing you changed is replaced. The action bar countdown and particles are on for new and upgraded servers; set `feedback.warmup-action-bar` or `feedback.particles.enabled` to `false` to turn them off.

Full changelog: https://dynastyplugins.com/dyhomes/versions/1.3.0
