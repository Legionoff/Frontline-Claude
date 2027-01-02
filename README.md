# Frontline Gamemode

Fabric mod for Minecraft 26.3 (server-side; the client part is optional and only adds a rebindable key for the menu).
King-of-the-hill tug-of-war: two teams fight over one capture point at a time and pull the rope along ordered points.

## Build
Pushing to GitHub runs the `build` workflow; the jar is in the run's artifacts, and on `main` also in the **latest** release.
Requires Fabric Loader >= 0.20.0, Fabric API, Java 25. Put the jar in the server's `mods` folder.

## Permissions
Everything that edits the game (rounds, points, settings, assigning other players) needs operator rights (`/op`).
Everybody else can only open a small menu (key K or `/frontline menu`) and pick their own team, or use `/frontline join red|blue|leave`.

## Commands (permission: gamemaster)
- `/cappoint create <name>` · `remove <name>` · `list` · `center <name>` · `move <name> earlier|later`
- `/cappoint edge <name> pos1|pos2 [x y z]` (without coordinates: your position; height counts). Names with non-ASCII letters or spaces need quotes.
- `/frontline start|stop|pause|resume|menu`
- `/frontline side red|blue|yellow|green start|end` · `/frontline swap` (line ends, see below)
- `/frontline time capture|hold <seconds>` (default 60 / 60)
- `/frontline team red|blue|yellow|green|none <players>` · `team auto` · `/frontline teamcount 2|3|4`
- `/frontline preset save|load|delete|list <name>`

Points are ordered from the Red base (first) to the Blue base (last); the central point is where the round starts.
Red pulls the rope toward the last point, Blue toward the first (`/frontline swap` flips it).
The menu (key K by default, rebindable in Controls, or `/frontline menu`) offers every function, including creating points, setting their corners at your position and reordering them (`/cappoint` commands still work too, plus `/cappoint rename`).
Add-on: [Frontline Respawn](https://github.com/Legionoff/Frontline-Respawn-Claude) (teams, class deploy screen, per-sector team spawn points).
Languages: English, Russian, German, Ukrainian (chosen from the player's client language).
Data lives in `config/frontline/` (`state.json`, `presets/`).

## Moving a map from singleplayer to a server
Points, their coordinates, the central point, times and rollback settings are stored inside the world folder in `frontline_points.json`
(updated automatically on every change). Copy the whole world folder to the server (with the mod installed) and everything is there
when the server starts. If you replace the file while the server runs, use `/frontline reload`.
Presets (`/frontline preset ...`) are stored in the world folder too (`frontline_presets/`), so they move with the map. Presets from the old config folder are still found and can be loaded.
Teams are not copied because player IDs differ between singleplayer and a server.

## Teams
The game runs with 2 (Red, Blue), 3 (+ Yellow) or 4 (+ Green) teams; set the number in the menu (Settings) or with `/frontline teamcount`.
The team with the most players on the active point captures it; a tie for the lead pauses the capture.
Each team belongs to one end of the line of points: teams at the START (first point) push toward the last point, teams at the END
push toward the first. By default Red and Yellow are at the start and Blue and Green at the end; change it in the menu
(Capture points > Line ends) or with `/frontline side`, and `/frontline swap` flips every team.
Any combination works, e.g. Red and Blue together at one end.
whoever holds a point for long enough moves the front, and holding the last point of your direction wins the round.

## Game modes: Frontline and Breakthrough
The main switch is in the menu (hub, lever) or `/frontline mode frontline|breakthrough` (a running round is stopped).
- **Frontline** - the tug-of-war described above (2-4 teams).
- **Breakthrough** - Red vs Blue only. The defenders start with every point; the attackers take them one by one, in order
  (first point -> last point). Capturing works as usual (more players than the enemy on the point, capture then hold time, rollback
  when the point is empty or the defenders are stronger), but the defenders cannot capture - they only stop the attackers. Once a point
  is taken and held it stays taken and the next point becomes the target. The attackers win when the last point falls.
  The defenders win when the optional time limit (menu: Settings, or `/frontline timelimit <minutes>`, 0 = off) runs out.
  Choose the attackers with the banner button on the capture points page or `/frontline attacker red|blue`;
  the attackers' base is the start of the line (reorder points with `/cappoint move` if needed).
  Outlines and the top bar show defended (defender colour), being taken (attacker pale colour) and held (attacker colour) points.

Add-ons (Frontline Respawn) keep working: the active sector, the team bases and the active teams are reported the same way in both modes.

## Beta: polygon points and multi-level outlines (1.3.0-beta)
This branch (`beta`) is a test version; the stable jar stays on `main` / the **latest** release.
- **Shapes.** Every point is a *box* (pos1/pos2, as before) or a *polygon* with any number of corners (at least 3), extruded between a bottom and a top.
  Menu: Capture points > click a point > *Shape*; polygon points get *Add corner at my position*, *Remove last corner*, *Remove all corners*,
  *Set bottom / top to my height*. Switching a box to a polygon turns it into a 4-corner polygon, so nothing has to be set again.
  Commands: `/cappoint shape <name> box|polygon`, `/cappoint vertex <name> add [x y z] | remove <n> | list | clear`, `/cappoint height <name> <min> <max>`.
  Preview of all points (operators only; one switch for all points on the Points page or `/cappoint preview`; switched off when a round starts): every corner is numbered (the same number as in `vertex remove <n>`), every corner gets a marker (green = first, orange = last), neighbouring corners are joined by blue lines and the line closing the sector is dashed pink.
  Corners are block positions (their centres are used); the height is taken from the lowest and highest corner unless set with `height` / the menu.
- **Outline levels (per point).** Every point has one outline line at the bottom by default. Extra lines are added one by one, each at a height (Y) you choose:
  Menu: Capture points > click a point > *Add outline line at my height* (stand at the wanted height), *Remove highest extra line*, *Remove all extra lines*.
  Commands: `/cappoint outline <name> add [y] | remove [y] | clear | list` (without `y`, your own height is used; up to 16 extra lines per point).
- Worlds saved with this beta keep polygon data in `frontline_points.json`; the stable 1.2.0 ignores it (polygon points would count as incomplete there).
