# OSC Essentials (Fabric, Minecraft 26.2)

**Status: not yet compiled or tested in game.** Expect that the first build may report errors.

Server-side mod: players do not need to install it. Needs Fabric Loader and Fabric API.

## Build
Online: put these files (including the hidden `.github` folder) in a new GitHub repository,
open the Actions tab, and download `osc-essentials-jar` from the finished run.

On your PC: install JDK 25, then run `gradlew build` (Windows) or `./gradlew build`.
The jar is in `build/libs/` (use the one without `-sources`). Put it in `mods/`.

## OSC commands (operators)
Right-click fires an item. There is a 1 second cooldown.

| Command | Result |
|---|---|
| /osc stab | Stabshot |
| /osc nuke | Nuke Shot rod |
| /osc nuke <rings> <extraTNT> | Nuke Shot rod with those settings |
| /osc rain | Rain rod (60 seconds of rain) |
| /osc rain <seconds> | Start rain now |
| /osc arrowstab | Arrow Stabshot: 300 arrows down at once |
| /osc railgun | Arrow Railgun: 150 fast arrows at once |
| /osc volley | Arrow Volley: three 360 degree arrow waves |
| /osc wither | Wither Cannon: three waves of blue skulls, breaks obsidian |
| /osc lightning | Lightning Shot |
| /osc wolf <count 1-200> <armor true/false> | Wolf Shot |
| /osc pearl <x> <y> <z> <player or mob> | Pearl Shot: brings the target to that spot |
| /osc pearlnuke <1-1000> <kit> [team] | Pearls fall from above you, each becomes an NPC where it hits |
| /osc voidrod <player> | Void Rod for that player |
| /osc stasis <x> <y> <z> | Stasis Rod |
| /osc totemstasis <x> <y> <z> | Stasis Totem of Undying |
| /osc mob <entity> <amount 1-200> | Mob Shot rod |
| /osc craftable true/false | Crafting of OSC items (default off) |
| /osc singleuse true/false | Rods used up on firing (default on) |
| /osc oponly true/false | Only operators can fire rods (default on) |

/immortal [players] toggles immortality: damage still lands but health stops at half a heart.
/halfheart [players] toggles the target's max health between 1 heart and 10 hearts.

## NPCs (operators)
[who] is a team name, one NPC name, or all (the default).

| Command | Result |
|---|---|
| /npc kit <name> | Kit for NPCs spawned from now on |
| /npc spawn <username> [team] | One NPC with that name and skin |
| /npc army <1-1000> <team> | Random made-up names, random skins |
| /npc fight <team1> <team2> | The two teams fight |
| /npc attack <entity> [who] | Chase and hit a target |
| /npc follow [who] / look [who] | Follow you / watch you |
| /npc face [who] | Snap to the nearest of north, east, south, west |
| /npc move <blocks> <north/south/east/west/forward/back/left/right> [who] | Walk there |
| /npc tp here [who] / tp to <who> | Bring NPCs to you / go to them |
| /npc stop [who] | Stand still |
| /npc remove all / team <team> / npc <name> | Delete NPCs |

A dying NPC posts a death message and a left-the-game message.
For big battles run /gamerule max_entity_cramming 0, or crowded NPCs will suffocate.
Wither skulls only break blocks while the mob_griefing gamerule is on.
NPCs walk in straight lines and do not pathfind. Skins come from npcPool in osc_essentials.json.

## Recipes (when craftable is true)
Shapeless: fishing rod + nether star + one of:
stab netherite ingot, nuke TNT, rain water bucket, wolf bone (40 wolves, no armor),
wither wither skeleton skull, railgun spectral arrow, arrowstab arrow, volley bow,
lightning lightning rod. Other items are command only because they need settings.

## Essentials
/gmc /gms /gma /gmsp /heal /feed /freeze /unfreeze /immortal /halfheart /totem [targets]
/hunger /durability /repair /top /endersee /pvp /mutechat /clearchat /recording
/setwarp /delwarp /warp, /kit save|load <name> [targets] (load replaces the inventory)

Not included from ScriptedEssentials: nicknames, skins, inventory rollback, invsee, NPC/fake
messages and custom join/death messages. Vanilla already covers /ban and keepInventory.

Test strikes in a copy of your world. They destroy terrain permanently.
