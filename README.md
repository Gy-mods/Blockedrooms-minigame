# Blocked Rooms

A Backrooms-style maze minigame for Paper 1.21.9 to 26.3 (`/brooms`, short for B-Rooms). Players wait in a lobby, get
dropped at random spots in a freshly generated maze, and try to survive 9 rounds while skeletons, mimics and armor
stands hunt them and the maze shifts every minute. Millet puffs give points to buy items from barrels; sprinting
costs stamina; caught players are down until someone revives them.

## Setting up an arena

```
/brooms create test
/brooms test setpos 20 -61 20 60 -61 60     maze area: two corners, the floor goes at the lower y
/brooms test floorwidth 3                   hallway width (default 3); walls are always 1 thick
/brooms test wallheight 4 closed            wall height (default 4), closed = roof on top, open = no roof
/brooms test clonemaze up 4                 where the clone maze goes (default: 4 empty blocks above the maze)
/brooms test minplayers 2                   the countdown starts at this many players
/brooms test maxplayers 8
/brooms test setlobby                       where you stand (or: setlobby x y z)
/brooms test preview                        optional: build both mazes now to look at them
/brooms save test                           saves and opens the arena
```

- After `create` or `edit` you can leave out the arena name: `/brooms floorwidth 3`.
- `setpos pos1` / `setpos pos2` set one corner at a time (your position, or `pos1 x y z`). `~` works.
- `clonemaze up|down <n>`: the clone is the same size as the maze, with `n` empty layers between them. Save checks
  that both mazes fit in the world's height.
- `/brooms edit test` closes the arena for changes; only when nobody is in it.
- `/brooms delete test`, `/brooms test info`, `/brooms list`.
- `/brooms give <item> [player]`: a barrel item, for testing (items only work inside a game).
- `/brooms machine place <vending|gambling>`: puts a machine down on the block you look at, facing you (to look at).
- `/brooms machine capture <vending|gambling>`: copies a machine you built into config.yml. Build it free-standing
  (crafter at the bottom, chiseled bookshelf or shelf on top, anything you like left/right of it and on top), look at
  its bottom block and run it; front = the way the top block faces. Used from the next game on.
- The maze generator keeps only about 10% of the dead ends (`maze.dead-ends`); the rest get one more opening.
- Admin permission: `brooms.admin` (ops). Playing: `brooms.play` (everyone).

## Playing

- `/brooms join [arena]`, `/brooms quit` (also `/brooms test join`, `/brooms test quit`).
- Lobby countdown: 30 s once min players are in; it stops and resets if players leave.
- New mazes (original + clone) are built when someone joins the empty lobby, at most once every 15 s per arena. The
  game waits for them if the countdown ends first.
- The game: 9 rounds of 60 s. The sidebar shows the round, the **Mazeshift** countdown, your points and how many
  players are standing / down.
  - Every round starts with new monsters (spawned where nobody can see them, at least 12 blocks away), fresh millet
    puffs and 9 barrels, all in the maze players are in.
  - At the mazeshift all of that is removed and everyone (down players' bodies too) moves to the nearest open spot of
    the other maze (original <-> clone). 30 s later the maze they left gets a new layout, ready for the next shift.
  - Whoever still stands after the 9th round wins.
- **How many monsters**: round 1 gets one per 800 square blocks of maze, skeletons only. That grows evenly to twice as
  many in the last round. From round 2 some are mimics (15% growing to 50%, never more than skeletons) and a few
  armor stands (up to 20% in the last round). A 41 x 41 maze: 2 skeletons in round 1 ... 2 skeletons, 1 mimic and
  1 armor stand in round 9. The server log shows each round's numbers.
- **Stamina** is the XP bar: sprinting empties it in 5 s, it refills in 6 s starting 1 s after you stop sprinting.
  Empty means no sprinting (the food bar drops to 3 drumsticks; that's how Minecraft stops sprinting) until it's back
  to 20%.
- Monsters catch you by touching you. The wooden sword and the totem only knock one out: it rises again right away
  somewhere else (out of everyone's sight, at least 12 blocks away), so a round never runs out of monsters. They walk the hallways
  (straight on until a wall makes them turn, sometimes a side hallway) and run at anyone they can see: walls block
  their view (tested), and they only see in front of them (180 degrees), except within 2 blocks. Out of sight, they
  run to where they last saw you and walk on from there.
  - **Skeleton**: no bow; walks ~2.2 blocks/s, runs ~4.2 (about a walking player; sprinting is 5.6).
  - **Mimic**: a mannequin with a random player's skin and their name with one letter wrong. Moves like a skeleton.
  - **Armor stand**: skeleton skull on a stand. Frozen while any player looks at it (on screen and not behind a
    wall, like a creaking). Walks at half a skeleton's speed; when it sees you and nobody looks, twice a running
    skeleton's speed.
- **Millet puffs**: little white balls (always turned towards you) on the middle line of every hallway, one block
  apart. Walk through one: 1 point and a crunch. About 2% are **big puffs** (a little snow block): 5 points.
- **Barrels** (small, on random floor spots, labelled with item and price): click one (either button) to buy what's
  in it; the barrel disappears. Each barrel holds a random item; cheaper ones turn up more often:

  | Item | Price | What it does |
  |---|---|---|
  | Crystal (sugar) | 20 | Right-click: Speed II for 10 s |
  | Energy Shot (bread) | 20 | Right-click, eaten at once: full stamina that doesn't drain for 15 s (XP level counts down) |
  | Teleporter (ender pearl) | 30 | Right-click: a random spot of the maze, never within 8 blocks of a monster |
  | Revive Potion (ghast tear) | 30 | Right-click a down player's body: they're back up where they lay |
  | Totem of Undying | 40 | Only while you hold it: when something catches you, the totem is used up, you stay up and that monster is knocked out |
  | Wooden Sword | 40 | Hit a monster: it's knocked out and the sword breaks |
  | Backshroom (brown mushroom) | 50 | Right-click: nothing can catch you for 5 s (shown as Resistance), but Darkness for 6 s |
  | Wooden Pickaxe (the original's hammer) | 20 | Right- or left-click a wall between two rooms: a hole 2 blocks high at the floor, then it breaks. Never the outer wall |
  | Sus Pressure Plate (land mine) | 30 | Right-click the floor to put it down (a gold plate, hard to see on the yellow floor). Armed after 1.5 s; whoever steps on it first (player or monster) sets it off: everyone within 3 blocks is down, monsters there are knocked out. Walls stop the blast |

  Prices, how often each turns up and the durations are in config.yml (`barrels.items`), names and descriptions in
  messages.yml (`items`).
- **The inventory is locked** in the lobby and the game: items only live in the hotbar (each in its own slot, they
  don't stack), nothing can be moved, put in the off hand, dropped or picked up. With all 9 slots full, barrels
  won't sell you more until you use something.
- **Machines** (from round 3, one per round at most, gone at the mazeshift; "A vending/gambling machine appeared"
  in chat): a column of two blocks against a wall inside a room, a crafter at the bottom (what you get pops out of it)
  and trapdoors on both sides.
  - **Vending machine**: a chiseled bookshelf full of books on top. Right-click a book to buy it; the books all look
    the same, only the name tag under each column tells its price (20 / 30 / 40 by default, each column with its own
    item list). Once a book is bought it's gone.
  - **Gambling machine**: a shelf on top. Click the machine (either button), 10 points a roll: the three items on the
    shelf roll and stop one by one, always as three of a kind, and half a second later you get it. Snowballs (40%):
    20 points if you're within 3 blocks. TNT (20%): blows up everyone within 4 blocks. Dirt (10%): nothing. Chest
    (30%): a random item (every item equally likely) if you're within 3 blocks. Walls block all of these. One roll at
    a time.
  - Everything is in config.yml (`machines`): the round they start, chance, which kind, the blocks (wood types,
    trapdoors, whatever; or copy your own build with `/brooms machine capture`), the book, columns with prices and
    items, the price tag item, the roll price, timing, and the outcomes (what the shelf shows, how often, what it
    does, points, radius, items). Texts are in messages.yml.
- Players have half a heart. Caught (or dead any other way) means **down**: your body (your skin, sleeping pose) lies
  on the floor where you were caught, and your camera stays on it (spectator, locked to the body) until someone
  revives you. When everyone is down the game is over; at the end of the game everyone leaves (in proxy mode: back to
  where they came from). Nobody can join a running game; when the last player is out, the arena resets.
- Name tags of real players and mimics show through walls (vanilla behaviour), so mimics look like players there too.
- In the lobby and the maze: adventure mode, no hunger, no fall damage, no jumping (the lobby has no damage at all).
  Everything a player had (items, game mode, place, health, XP, effects) is saved in `snapshots/` and given back
  when they leave, or on their next join after a crash.

## Proxy mode (Velocity)

`/brooms proxy test enable` (one arena per server; `disable` to turn it off). Players who connect to this server go
straight into the arena's lobby; admins (`brooms.admin`) don't and join by hand. Players who quit, get caught or win
go back to the server they came from, and players who arrive during a running game are sent back too.

Put the **same BlockedRooms.jar into Velocity's plugins folder** as well: that part remembers where each player came
from. Without it, players go to `proxy.fallback-server` (config.yml), or get kicked when that's empty.

## Files

- `config.yml`: countdown, rounds and their length, rebuild delay, health, PvP, stamina, machines, monsters (spawning formula,
  speeds, sight range, field of view, spawn distance, turn chance), millet puffs (points, big ones, sound), barrels
  (per round, item prices, weights, durations), maze cooldown/speed/loops/dead ends/blocks, sidebar, proxy.
- `messages.yml`: every text, the titles, the sidebar lines and the item names/descriptions (MiniMessage).
- `arenas/<name>.yml`: arena setup.

## Supported versions

- **Paper 1.21.9, 1.21.10, 1.21.11, 26.1.x, 26.2 and 26.3**: the same jar, each one played through in-game (v0.5.0,
  2026-10-26: monsters, mimics, armor stands, puffs, barrels, all items, mazeshift, down, revive, end of game); v0.6.0 and
  v0.7.0 compile against all of them and were played on 1.21.11. Not older than 1.21.9: mannequins (mimics, bodies) came
  with 1.21.9. Paper 1.21.x needs Java 21, 26.x needs Java 25.
- **Updating**: config.yml has a `config-version`; older files are updated on startup (new settings added with their
  comments, your own values kept). messages.yml isn't rewritten: new texts come from the built-in defaults (since
  0.7.0; 0.6.0 showed their names instead), and changed default texts only show after deleting messages.yml.
- **Velocity** (proxy mode, optional): tested on 4.3.0; the Velocity part also compiles against 3.4.0 and 4.0.0.

## Building and testing

- `tools/deploy.ps1` builds with Maven (IntelliJ's bundled one) and JDK 25, and copies the jar to the test servers.
  The jar itself is Java 21, so it runs on all the Paper versions above; JDK 25 is only needed because Velocity 4's
  API is Java 25.
- Test network in `servers/` (`start-all.bat`): Velocity on port 25565 for the whole LAN (join with `localhost` or
  this PC's LAN address, e.g. 192.168.1.17), `hub` (25595, RCON 25596) and `brooms1` (25597, RCON 25598, arena
  `test` in proxy mode, min 1 player); the Paper servers only accept the proxy. You arrive on the hub: `/server
  brooms1` takes you into the game. `python tools/rcon.py "brooms list"` talks to brooms1.
- The maze logic (layout, blocks, nearest open spot, puff positions), the misspelled names, the stamina bar, the
  spawning formula, the dead-end removal and the config.yml update (from a 0.5.0 file) have unit tests (`src/test`).
- Bigger mazes mean more puffs (one entity each): about 2 per cell.

The mazes are generated by Blocked Rooms itself (recursive backtracker plus a few extra openings, `maze.loops`), not
by the MazeGenerator plugin: that one is closed source with no API, and the game needs to know where every hallway is.

## License

MIT (see LICENSE): free to use, change and share.
