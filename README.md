# Kinwright

A director for Mobwright NPCs that live like players ("kin"). Every few seconds each kin weighs what it could do next, the
work is shared out so two kin don't do the same thing, and each one carries out its part. Needs Mobwright.

## Step 1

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

## Step 2 (this version): working together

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

## Making an NPC kin

Make a Mobwright NPC as usual (config/mobwright/npcs), place it where its chests are, and name its id in
`config/kinwright/kin.json`:

```json
{ "kin": { "settler": { "diligent": 0.7, "caring": 0.5, "wants": { "wood": 64, "stone": 64, "food": 16 } } } }
```

Then `/kin reload`. Settings for the director, helping and chunk loading are in `serverconfig/kinwright-server.toml`.

## Commands (every player)

- `/kin help on|off`: whether kin come and help you unasked

## Commands (operators)

- `/kin list`: every kin, where it is, what it's doing, and how many chunks it keeps loaded
- `/kin why [npc]`: what it thought of last time, with the scores and reasons (the nearest kin if none is named)
- `/kin think`: think now instead of waiting
- `/kin chunks`: chunk loading settings and who loads what
- `/kin reload`: read kin.json again

## Building

Kinwright builds against the Mobwright jar named in gradle.properties (`mobwright_jar`). Build that first with
`gradlew jar` in ../Mobwright. It needs a Mobwright with the hooks for other mods (role overrides, `NpcEntity.goals()`).
