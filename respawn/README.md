# Frontline Respawn

Add-on for [Frontline Gamemode](../README.md) (Fabric, Minecraft 26.3, server side; requires Frontline >= 1.1.0).
After dying, a player is moved to an **observation point** where he sees the battlefield from the side and chooses a **class**.
Pressing DEPLOY teleports him to a **spawn point of his team for the currently active sector** and hands out the class
(weapons, food, armor that is already worn). Like the deploy screen in Call of Duty / Battlefield.

## Control center (operators only)
Press the menu key (default **J**; change it under Options > Controls > Key Binds > Frontline Respawn) or use `/frespawn menu`.
Only operators can open and use it; everybody else gets nothing (players on the deploy screen get their class menu instead).

| Section | What you do there |
|---|---|
| Observation point | set it at your position/view direction, teleport there, remove |
| Spawn points | team -> sector -> list of points: add at your position, teleport, delete (several points = random) |
| Classes | list -> class page: **loadout editor** (drag weapons, food, armor in; shift click sends items up), rename (chat prompt), icon (item on cursor), duplicate, allowed teams, **save my inventory into the class** (or: new class from my inventory), give to me, delete |
| Settings > Deployment | respawn mode, spawn protection (0-8 s), class change window, remember last class, deploy delay (observation mode) |
| Settings > Activation | only during a round, ask players without a team, ignore deploy screen on capture points, deploy screen at round start (observation mode) |
| Settings > Data | reload from file, release all players, clear spawn points / classes / observation point |
| Setup check (hub) | what is still missing; *Preview deploy screen* shows the class menu as players see it |

Closing the loadout editor saves the class. The same things are available as commands:
`/frespawn observer|spawn|class|set|force|release|reload|status` (every position command also accepts `x y z [yaw pitch]`).
If a team has no point for the active sector, the nearest sector is used (first toward the team's own base).
Everything is stored in the world folder (`frontline_respawn.json`). Sectors are matched by their Frontline name,
so spawn points of a renamed sector have to be set again.

## What players see
**Instant mode (default)**
1. Players choose a team in this mod (menu key / `/deploy team`) or in Frontline - either works.
2. When a Frontline round starts, everybody with a team is teleported to a spawn point of his team (for the active sector) and the class menu opens.
   Players without a team get the team menu first, then the teleport and the class menu. Players who join or pick a team later are handled the same way.
3. After death the player respawns straight at the team spawn with the chosen class and a few seconds of damage protection (0-8 s, setting).
4. A player can open the class menu any time (menu key or `/deploy`). Inside the *class change window* (seconds after spawning, setting) the new class is equipped at once;
   later the chat says that the new class is received after the next death.

**Observation mode** (setting *Respawn mode*): after death the player appears at the observation point, invisible, picks a class and presses DEPLOY
(compass = class menu, nether star = deploy, `/deploy`). Players on this screen do not count for capturing points.

Tip: enable the *immediate respawn* game rule so the vanilla death screen does not get in the way, and *keep inventory*
so nothing is dropped on the ground (the class replaces the inventory anyway).

## Build
`gradle build` in the repository root first (creates the Frontline jar), then `gradle -p respawn build`; the GitHub workflow does both.
Put both jars into the server's `mods` folder.
