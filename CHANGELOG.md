# DyHomes 1.1.0

This release adds teleport requests between players. Homes, warps, settings and translations from 1.0.0 are kept.

## Added

- **Teleport requests.**
  - `/tpa <player>` asks to teleport to a player; `/tpahere <player>` asks a player to come to you.
  - The other player gets clickable Accept and Deny buttons, or answers with `/tpaccept [player]` and `/tpdeny [player]`.
  - `/tpacancel` withdraws your request, and `/tpatoggle` turns incoming requests off or on. That choice is saved.
  - The player who moves goes through the usual warmup, safety check, `cooldown.tpa` and `economy.prices.tpa`, and can use `/back` afterwards.
  - Requests expire after `tpa.expire-seconds` (60). `tpa.here: false` turns off `/tpahere`.
  - Permissions: `dyhomes.tpa`, `dyhomes.tpahere` and `dyhomes.tpatoggle`, all given to everyone by default.
- **Works next to EssentialsX.** With `tpa.enabled: auto` (the default), DyHomes passes these commands on to EssentialsX when it is installed, so its `/tpa` keeps working. Set `tpa.enabled: true` to use DyHomes requests instead, or `false` to turn them off.

## Fixed

- Help texts that were never edited in 1.0.0 are replaced with the new wording after the upgrade. Edited texts are kept.

## Upgrading

Stop the server, replace `DyHomes-1.0.0.jar` with `DyHomes-1.1.0.jar` and start it again. New settings and messages are added; nothing you changed is replaced.

Full changelog: https://dynastyplugins.com/dyhomes/versions/1.1.0
