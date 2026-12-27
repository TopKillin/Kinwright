Mobwright NPCs that live like players. Each one ("kin") keeps deciding what to do next: gather supplies, look in on you, help you work or fight, put up buildings, and earn its own achievements.

**Install:** put this jar and [Mobwright](https://github.com/TopKillin/Mobwright/releases) 0.1.0-beta.5 or newer in the `mods` folder of a NeoForge 1.21.1 install (21.1.150 or newer). On a server, the server and every player need the same versions. This is a beta, so back up your worlds.

**Start:** make a Mobwright NPC, name its id in `config/kinwright/kin.json`, type `/kin reload`, and place it beside a chest. `/kin why` shows what it's thinking. The [README](https://github.com/TopKillin/Kinwright#quick-start) has a quick start.

- **Gathering:** kin keep the chests at home stocked with wood, stone and food, and keep their chunks loaded while they work
- **Looking in on you:** they visit players who died, are hurt (with food) or haven't been seen for a while
- **Working together:** they chop, mine, farm and fight beside you. Sneak and right-click one to ask it along
- **Buildings:** they pick a site, craft the parts, gather the right wood, and ask in chat for what they can't make
- **Achievements:** each kin earns its own from a list you can change, announced in chat. `/kin achievements` shows them
- **With [Worldwright](https://github.com/TopKillin/Worldwright) (optional):** kin side with a faction, stay off other factions' land, and go home to defend it when it's fought over
