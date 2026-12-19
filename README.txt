This mod adds a range of survival elements and effects to the game, designed to increase the difficulty of the game.

It is a dependency to the Zombie Survival Kit version 2.0.0 and above, but can also be used on its own.

The main features added by the mod are the six systems of Infection, Injury, Decay, Rust, Sound Following and Locked. The specifics of each system can be configured specifically in the configuration file.

Besides, a series of potion effects have been added to the module, some of which can be combined to create new effects.

You can add it to the mod pack.

Local build and installation (Minecraft 1.20.1, Forge 47.3.0, Java 17)
-------------------------------------------------------------------
Run gradlew build (or gradlew assemble to package without the unit tests).
Install only build/libs/sona-<version>.jar in the Forge instance's mods folder.
It includes the inventory observer and MixinExtras via Forge JarJar. The
same file is a regular fg.deobf dependency; game classes are at the root.
Do not install intermediate archives from build/intermediates/sona, old Sona
JARs, or any previously used experimental handler-service JAR.

For development, use the normal ForgeGradle runClient, runServer,
runGameTestServer or runData tasks, or the generated IDE run configurations
with their prepareRun...Compile step enabled. Regenerate older IDE run
configurations (gradlew genIntellijRuns for IntelliJ) so GameTest uses
run-rot-tests, client/server use run, and data uses run-data. Development
runs use the main source set and the observer on the runtime classpath.
Remove old sona-dev.jar and sona-handler-service-dev.jar from run folders.
