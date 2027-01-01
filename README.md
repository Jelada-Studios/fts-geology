# FT's Geology

A Minecraft mod that builds the world from a model of plate tectonics. Each plate has its own direction and speed, and how neighbours move decides whether their edge is a mountain belt, volcanic arc, rift or ocean ridge. The plates are a snapshot: nothing moves in play. The same model then runs the living parts of the world: earthquakes come from its faults, volcanoes sit where magma would rise, hot springs and geysers follow the heat, rivers drain the land it made, and the weather moves over it.

![A wooded mountain range above a winding river](https://raw.githubusercontent.com/wiki/Jelada-Studios/fts-geology/images/01-mountain-range.jpg)

**Minecraft 1.20.1, Forge 47 or newer. No other mods needed.** 0.13 is a beta for Forge. On NeoForge 1.21.1 the latest version is 0.12.

The [wiki](https://github.com/Jelada-Studios/fts-geology/wiki) explains everything in detail. In game, the field guide (book + copper ingot) does the same.

Questions, screenshots and ideas are welcome on the [Discord server](https://discord.gg/cgDVKHvxvr). Bugs go to the [issues page](https://github.com/Jelada-Studios/fts-geology/issues) with your log.

## What it adds

- **Terrain.** The default world type is FT's Geology (Relief): 960 blocks tall (y -64 to 896), 10 m to a block both ways, the sea at y 63. Mountain belts are pieced together from real range data, with forest, treeline, alpine meadow, scree, snowfields and glaciers following each range's climate. Everest, K2 and the Matterhorn are real terrain from 30 m data, one of each. "FT's Geology" (normal height) is still under World Type, and worlds made as "FT's Geology (Tall)" still open.
- **Plate boundaries.** Rifts, subduction zones, collision belts and transform faults, each with its own landforms, rock layers and ore deposits.
- **Ores.** Ore bodies you can find from the surface: porphyry copper under a rusty gossan cap and gold-bearing quartz reefs. Pan a stream for gold to find the reef upstream, tap the ground with the hammer to read the ore below, and keep finds in a field notebook.
- **Rivers and lakes.** A river network traced from the land. Each river runs in a valley of its own, U-shaped where slow and V-shaped where rocky, and tributaries join at an angle. Lakes have shelving shores and spill over their lowest sill; dry basins end in playas and salt crust. River water is its own block and still works as water for boats, farms and Create.
- **Earthquakes.** Each stretch of a fault builds up strain and breaks in its own time, at the world's own scale, with warnings that arrive with the P wave. Aftershocks, liquefaction, landslides and rockfall. Hot springs and rivers rebuild after a quake. A Seismic Isolator carries a building through shaking and fault slips in one piece.
- **Volcanoes.** Stratovolcanoes, shields, calderas and fissures, in three sizes and three states, each erupting in its own style: lava fountains, Strombolian bursts, Vulcanian blasts with ash columns, bombs and pyroclastic flows. Before an eruption: quake swarms, swelling ground, ash puffs and steam blasts. Flank cones, collapsed flanks and crater lakes.
- **Yellowstone.** One caldera in every new relief world, with the Upper, Midway, Lower and Norris geyser basins, Old Faithful, Grand Prismatic, Mammoth's terraces and hot ground that gives way underfoot. Its eruption is a 30-minute scene followed by an ash veil and a volcanic winter.
- **Hot springs and geysers.** Springs in four stages, mud pots, fumaroles, travertine terraces and geysers in three sizes. A soak heals you; raw food dropped in cooks.
- **Heat and power.** Heat exchangers, copper pipes and radiators that melt snow, keep greenhouses in season with Serene Seasons and warm rooms with Tough As Nails. A geothermal turbine on a well or a geyser, the gas engine, and with Create a crankshaft on either.
- **Farming and building.** Crops grow three times as fast on volcanic soil. Pozzolana and lime make Roman concrete, which cures under water and takes quake damage later than ordinary concrete; tuff bricks, polished tuff and pumice blocks.
- **Water and weather.** Soil wets and dries, pumping a well lowers the water table, fields watered from the sea turn salt. Storms drift on the wind, with rain shadows behind the ranges. With Serene Seasons, rain, rivers and the snow line follow the seasons.
- **Gases.** Firedamp by coal seams, carbon dioxide in craters and caves, natural gas and hydrogen sulfide over oil fields. Nine gases in all, with pipes, tanks, an electrolyser, a gas engine and a gas heater.
- **Instruments.** Geologist's hammer, fault compass, core drill, geothermal probe, gold pan, field notebook, geological map, seismograph network, weather station and volcano observatory.

## Older worlds

The new terrain needs a new world: the rivers, lakes, climate, forests, beaches and dunes of 0.13 appear only in worlds made with it. A world made with an older version keeps its own terrain, in new chunks as well. Earthquakes, volcanoes, weather, heating and the instruments work in it.

## Off by default

These settings in the world's `serverconfig/fts_geology.toml` stay off until you turn them on:

- `yellowstoneEruptions`: Yellowstone erupts on its own, once, between game days 60 and 200. The eruption can still be played with `/geology yellowstone erupt`.
- `stratoPlinianChance` (0): large stratovolcanoes can wake into a Plinian eruption that blows the summit off. A value such as 0.03 makes about one wake-up in thirty Plinian.
- `riverFloods` and `rainPondsInHollows`: flooding rivers, and ponds that fill hollows after rain.
- `soilWaterChangesGround`: droughts change the ground. Grass dies back in a long drought, a field away from water stays moist while its soil is wet, and soil soaks up water poured on it.
- `emergentEnabled`: player-built geysers. Water over rock over lava turns into a live geyser, which can blow up a base. Natural geysers do not need it.
- `serverReports`: a performance log in the world folder. Nothing leaves the server.

Commands are for operators, except `/geology report`, `/geology repair`, `/geology risk` and, with a rough answer and a wait between two searches, `/geology find` and `/geology field`, which every player may use. The client has an Eruptions page (Mods, FT's Geology, Config) with Performance, Balanced and Quality presets.

## Works with

Terralith and TerraBlender mods such as Biomes O' Plenty grow their biomes on the relief world, except on the Yellowstone plateau. With Tectonic or TerraFirmaCraft installed, the default world stays theirs and the mod's world is under World Type. Also Distant Horizons (far terrain from the mod's own map, redrawn after eruptions and quakes), Create, Electrodynamics, Serene Seasons, Tough As Nails, Flowing Fluids, C2ME, Chunky and Oculus with iterationT or Complementary. See [Compatibility](https://github.com/Jelada-Studios/fts-geology/wiki/Compatibility).

**FT's Geology: Feel the Nature** is a separate addon. Among other things it plays recorded rain and wind.

## Check your download

From 0.12.0-beta.1 on, release jars are built from the tagged source by GitHub Actions, not on anyone's computer, and each comes with its SHA-256 sum (`SHA256SUMS.txt` on the release) and a signed build provenance attestation. The one exception is 0.13.0-beta.1: Forge's server was down that day, so it was built on our own computer from the same tagged source and has the sum but no attestation.

- Compare the sum: `certutil -hashfile fts-geology-<version>.jar SHA256` on Windows, `sha256sum fts-geology-<version>.jar` on Linux, `shasum -a 256 fts-geology-<version>.jar` on macOS. The same sum is on the release page and on [jeladastudios.com](https://jeladastudios.com/fts-geology/).
- Check where it was built, with the [GitHub CLI](https://cli.github.com): `gh attestation verify fts-geology-<version>.jar --repo Jelada-Studios/fts-geology`

Only download the mod from [CurseForge](https://www.curseforge.com/minecraft/mc-mods/fts-geology), this repository's [releases](https://github.com/Jelada-Studios/fts-geology/releases) or [jeladastudios.com](https://jeladastudios.com/fts-geology/), which links to them.

## Support

FT's Geology is free and stays free. If you want to help it keep going, you can support Jelada Studios on [Patreon](https://www.patreon.com/c/JeladaStudios). Support does not unlock features or early versions: everyone gets the same mod.

## Bug reports

Open an [issue](https://github.com/Jelada-Studios/fts-geology/issues) with the mod version, your other mods and `logs/latest.log`. For terrain, add the world seed and the coordinates.

## Building

Java 17. Run `./gradlew build` and take the jar from `build/libs/`. Use `build`, not `jar`: the game needs the reobfuscated jar.

## License

FT's Geology is source-available. You can read the code, change it by hand and share your version if you credit us, use another name and keep the same license. You may not sell it, use AI to change or republish it, or train AI on it. Textures, models and sounds are all rights reserved. The full text is in `LICENSE`; data and sounds from others are listed in `CREDITS.md`.

The releases 0.11 and 0.12 are under the GPL-3.0, those up to 0.10 under the MIT License.
