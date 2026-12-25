# Strength SMP (Fabric 1.21.11)
- Everyone starts at Strength 2. Lowest is 1, highest is 5.
- Kill a player: +1. Die to a player: -1. Other deaths change nothing.
- Killing someone at 1 gives nothing.
- /strength shows your level.

## Build
Install JDK 21 and Gradle 9.2+, then run `gradle build` in this folder.
The mod is build/libs/strength-smp-1.0.0.jar.
Or upload this folder to a GitHub repository and download the jar from the Actions tab.

## Install
Put the jar and Fabric API in the server's `mods` folder.

## Weapons and items
- Each player gets a random weapon: sword, axe, trident, mace, bow or crossbow.
- /ability uses your weapon's ability (strength 3+, 2 minute cooldown).
- /withdraw turns one strength level into a Strength Shard. Right-click it to use it.
- Reroll book (gold name): iron blocks in the corners, diamond blocks on the sides, emerald block in the middle. Right-click it for a new weapon.
- /strength shows level, weapon and ability status. /strength withdraw <amount> makes shards.
- Effect: levels 1-2 none, 3 = Strength I, 4 = Strength II, 5 = Strength III.
- Strength Shard recipe: golden apples in the corners, netherite ingots on the sides, nether star in the middle.
- Every player needs this mod installed to see the Strength Shard texture.
