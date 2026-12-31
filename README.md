# OSC Essentials (Fabric, Minecraft 26.2)

**Status: not yet compiled or tested in game.** Expect that the first build may report errors.

Server-side mod: players do not need to install it. Needs Fabric Loader and Fabric API.

## Build
Online: put these files (including the hidden `.github` folder) in a new GitHub repository,
open the Actions tab, and download `osc-essentials-jar` from the finished run.

On your PC: install JDK 25, then run `gradlew build` (Windows) or `./gradlew build`.
The jar is in `build/libs/` (use the one without `-sources`). Put it in `mods/`.

## OSC commands (operators)
| Command | Result |
|---|---|
| /osc craftable true/false | Crafting of OSC items (default off) |
| /osc stab, /osc railgun | Get Stabshot / Arrow Railgun |
| /osc mafia pull | Get Void Hook (yanks the target to you) |
| /osc mafia rod | Get Void Rod (drops the target into the void) |
| /osc nuke <rings 1-20> <extraTNT 0-500> | Nuke where you look, now |
| /osc stasis <x> <y> <z> | Get a Stasis Rod bound to that spot |
| /osc totemstasis <x> <y> <z> | Get a Totem of Undying bound to that spot |
| /osc rain <seconds 1-300> | TNT rain around you |
| /osc wolves <count 1-200> | Tamed, buffed wolves |
| /osc give <name> | Any item: stab nuke rain voidrod wolf stasis totemstasis wither railgun arrowstab volley lightning pearl pearlnuke voidhook |
| /osc singleuse true/false | Rods used up on firing (default on) |
| /osc oponly true/false | Only operators can fire rods (default on) |

Right-click fires a rod. There is a 1 second cooldown.

## Recipes (when craftable is true)
Shapeless: fishing rod + nether star + one of:
stab netherite ingot, nuke TNT, rain water bucket, voidrod echo shard, wolf bone,
wither wither skeleton skull, railgun spectral arrow, arrowstab arrow, volley bow,
lightning lightning rod, pearl chorus fruit, pearlnuke end crystal, voidhook lead.
Stasis items are command only because they need coordinates.

## Essentials
/gmc /gms /gma /gmsp /heal /feed /freeze /unfreeze /halfheart /totem [targets]
/hunger /durability /repair /top /endersee /pvp /mutechat /clearchat /recording
/setwarp /delwarp /warp, /kit save|load <name> [targets] (load replaces the inventory)

Not included from ScriptedEssentials: nicknames, skins, inventory rollback, invsee, NPC/fake
messages and custom join/death messages. Vanilla already covers /ban and keepInventory.

Test strikes in a copy of your world. They destroy terrain permanently.
