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
- Reroller: craft with 8 diamonds around 1 nether star, then right-click it.
