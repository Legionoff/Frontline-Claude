# Frontline Respawn

Add-on for [Frontline Gamemode](../README.md) (Fabric, Minecraft 26.3, server side; requires Frontline >= 1.1.0).
After dying, a player is moved to an **observation point** where he sees the battlefield from the side and chooses a **class**.
Pressing DEPLOY teleports him to a **spawn point of his team for the currently active sector** and hands out the class
(weapons, food, armor that is already worn). Like the deploy screen in Call of Duty / Battlefield.

## Setup (operators)
Open the hub with `/frespawn menu`, or use commands:

1. `/frespawn observer set` (your position and view direction; or `... set x y z [yaw pitch]`)
2. `/frespawn spawn add <red|blue|yellow|green> <sector> [x y z [yaw pitch]]` - for every team and every Frontline sector.
   Several points for the same team/sector are chosen randomly. If a team has no point for the active sector,
   the nearest sector is used (first toward the team's own base). `spawn list`, `spawn clear`, `spawn tp`.
3. Equip yourself (hotbar, inventory, armor, off hand) and run `/frespawn class save <name>`.
   `class give <name>` puts it back into your inventory to change it, `class icon <name>` uses the held item as menu icon,
   `class team <name> <team|all>` restricts a class to teams, `class rename|remove|list`.
4. `/frespawn set delay <s>` (wait on the deploy screen), `set protect <s>` (immunity after spawning),
   `set onlyround true|false`, `set roundstart true|false`.

Everything is stored in the world folder (`frontline_respawn.json`), like Frontline's points.
Sectors are matched by their Frontline name, so spawn points of a renamed sector have to be set again.

## What players see
- On death (after pressing Respawn) they appear at the observation point, invisible and frozen, and the class menu opens.
- ESC closes the menu to look at the map; the **compass** (hotbar) reopens it, the **nether star** deploys. `/deploy` does the same.
- Click a class to select it (the last used class is remembered), then DEPLOY. Players on this screen do not count for capturing points.
- At the start of a Frontline round everybody who has a team begins on this screen too (can be switched off).

Tip: enable the *immediate respawn* game rule so the vanilla death screen does not get in the way, and *keep inventory*
so nothing is dropped on the ground (the class replaces the inventory anyway).

## Build
`gradle build` in the repository root first (creates the Frontline jar), then `gradle -p respawn build`; the GitHub workflow does both.
Put both jars into the server's `mods` folder.
