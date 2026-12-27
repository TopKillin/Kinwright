# Kinwright

A director for [Mobwright](https://github.com/TopKillin/Mobwright) NPCs that live like players ("kin"). Every few
seconds each kin weighs what it could do next: gather supplies, look in on a player, help someone who's chopping or
fighting, put up a building, go for an achievement, or defend its home. The work is shared out so two kin don't do the
same thing, and each one carries out its part.

## Install

Put the Kinwright jar and the [Mobwright](https://github.com/TopKillin/Mobwright/releases) jar (0.1.0-beta.5 or newer)
in the `mods` folder of a NeoForge 1.21.1 install (21.1.150 or newer). [Worldwright](https://github.com/TopKillin/Worldwright)
is optional. On a server, the server and every player need the same versions. This is a beta, so back up
your worlds.

## Quick start

1. Make a world with cheats on.
2. Make a Mobwright NPC in `config/mobwright/npcs/settler.yml`:

   ```yaml
   settler:
     name: Sam
     title: Settler
     health: 40
     can-be-hurt: true
     equipment: { hand: iron_axe }
   ```

3. Name it in `config/kinwright/kin.json` (written the first time the game starts):

   ```json
   { "kin": { "settler": { "wants": { "wood": 64, "stone": 32, "food": 16 }, "builds": ["cottage"] } } }
   ```

4. `/mobwright reload` and `/kin reload`, then `/mobwright npc place settler` beside a chest. Sam's home is where he
   stands. `/kin why` shows what he's thinking.

## Gathering, visiting and chunk loading

- **Gather supplies.** A kin counts the wood, stone and food in the chests and barrels around its home and in its bags.
  If it's short, it picks a place in loaded land (a stand of trees, bare stone, or the fields at home), walks there,
  works with Mobwright's own lumberjack, miner or farmer job, and brings it home to the chests.
- **Check on players.** It goes to see a player who just died, is hurt (and hands over food if it has some), or whom it
  hasn't seen for a while. Only one kin goes to each player. Players in another dimension are left alone.
- **Character.** `diligent` makes supplies matter more, `caring` makes players matter more. Left out, each NPC rolls its
  own from its UUID, so two settlers of the same file aren't alike.
- **Chunk loading.** Busy kin far from every player keep a square of chunks around them loaded (3x3 by default, at most
  5 kin, off while nobody is online). The square moves with them and is saved with the world. A sleeping kin can be
  woken up this way when it wants to do something.

## Working together

- **Pitching in.** A kin notices a player within 48 blocks who is chopping trees, mining or farming (a few logs, stone or
  ripe crops in a row), walks over and does the same beside them with its Mobwright job. What it gathers goes into
  chests near the player if there are any, otherwise it brings it home. Two helpers per player at most; caring kin are
  keener, and a kin that needs the same supply at home anyway is keener still. Half a minute after the player stops,
  it goes home.
- **Fights.** When a player hits a monster or a monster hits them, kin nearby come and fight beside them, all of them.
  A kin below about a third of its health stays out of fights, and leaves one it's in.
- **Asking along.** Sneak and right-click a kin to ask it along for 5 minutes: it follows you, and helps with whatever
  you start doing, wherever you go. Do it again to let it go. In creative mode that click opens Mobwright's editor
  instead, as before.
- **Leave me alone.** `/kin help off` stops kin coming to help you unasked; asking one along still works.
  `/kin help on` turns it back on.

## Putting up buildings

- **A list of buildings.** Give a kin `"builds": ["cottage", "shed"]` in kin.json, with buildings from
  `config/mobwright/buildings` (Mobwright's `/mobwright building save` makes your own). It puts them up near its home
  one after the other, when nothing more urgent comes up: diligent kin get to it sooner. Write one as
  `{ "building": "shed", "turn": 90, "materials": false }` to turn it, or to build it without blocks.
- **Its own place.** It picks fairly flat, open ground within 24 blocks of its home: no trees, no water, nothing anybody
  made, not on its home and not on another building. Mobwright's builder job does the building, so `/mobwright task list`
  shows how far along it is.
- **Crafting.** It crafts what it needs from the chests at home, like a player at a crafting table: logs into planks,
  planks into stairs, doors, slabs, chests.
- **Gathering for it.** What it's short of in wood and stone it goes and gets, on top of what it keeps for itself, and
  the right kind: spruce stairs take spruce logs, so it looks for spruce trees, and oak in the chest doesn't count.
- **Asking.** What it can't make or gather, like glass, torches or a bed, it builds around, and then asks in chat:
  "I need 1 Red Bed, 5 Glass Pane and 2 Torch to finish the cottage. Could someone put some in my chest?" It looks
  again every two minutes, and asks again at most every ten.

## Achievements

- **Their own list.** Each kin keeps count of what it does: logs, stone and food gathered, buildings finished, things
  crafted, monsters defeated, times it helped a player, visits, and food given to hurt players. Doing enough earns an
  achievement, and everyone online hears it: "Sam has made the achievement [Timber!]" (point at it for what it was).
- **Going for the next one.** What gets a kin closer to its next achievement is worth a little more to it, and a
  diligent kin that's well on the way gathers for one even when its chests are full. `/kin why` says so: "and it's on
  its way to 'Timber!' (12 of 16 logs gathered)".
- **`/kin achievements [npc]`**, for every player, shows what the nearest kin (or that one) has earned, and how far it
  is with the rest.
- **Your own.** They're in `config/kinwright/achievements.json`, written the first time with 14 to start with. Each has a
  title, a description, a counter (wood, stone, food, built, crafted, monsters, helped, visits, gifts, defended) and an amount.
  `"announce": false` keeps them out of chat. A kin that has done enough already earns a new one at once.

## With Worldwright

Worldwright isn't needed. When it's installed too, kin live in its world of factions:

- **A side.** A kin sides with whoever owns the land its home is on. `"faction": "river_folk"` in kin.json picks one,
  `"faction": "none"` keeps it out of it. `/kin why` shows its side.
- **Staying off other land.** It gathers and builds only on its own faction's land or on nobody's, and not where the
  land is fought over. `/kin why` says so: "the trees nearby are on another faction's land".
- **Defending home.** When the land its home is on is fought over (a raid, a siege), it drops what it's doing, goes
  home and guards it: "Our home is under attack! I'm going back to defend it." When it's over: "It's over. Our home is
  safe." A badly hurt kin stays out of it. This counts towards the Home Guard achievement.
- **Settling.** A finished building adds 25 to its faction's influence there, so the land becomes more theirs.
- **Other sides.** Players pledged to another faction (`/ww pledge`) get no help unasked; asking one along still works.

Kinwright finds Worldwright by name while the game runs, through its `WorldwrightApi`, so it builds and runs without it.

## Making an NPC kin

Make a Mobwright NPC as usual (config/mobwright/npcs), place it where its chests are, and name its id in
`config/kinwright/kin.json`:

```json
{ "kin": { "settler": { "diligent": 0.7, "caring": 0.5, "wants": { "wood": 64, "stone": 64, "food": 16 }, "builds": ["cottage"] } } }
```

Then `/kin reload`. Settings for the director, helping and chunk loading are in `serverconfig/kinwright-server.toml`.

## Commands (every player)

- `/kin help on|off`: whether kin come and help you unasked
- `/kin achievements [npc]`: what a kin has earned, and how far it is with the rest

## Commands (operators)

- `/kin list`: every kin, where it is, what it's doing, and how many chunks it keeps loaded
- `/kin why [npc]`: what it thought of last time, with the scores and reasons (the nearest kin if none is named)
- `/kin think`: think now instead of waiting
- `/kin chunks`: chunk loading settings and who loads what
- `/kin reload`: read kin.json and achievements.json again

## Building from source

Kinwright builds against the Mobwright jar named in gradle.properties (`mobwright_jar`): put Mobwright 0.1.0-beta.5 or
newer there (its release jar, or `gradlew jar` in ../Mobwright), then `gradlew build`.
