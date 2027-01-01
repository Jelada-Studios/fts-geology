# Credits

**FT's Geology** — Jelada Studios.

Code, design and worldgen: Jelada Studios.

## Special thanks

To the people below, for their support: questions that turned into features, reports that turned
into fixes, and encouragement at the right moment.

- **u/LLoadin**
- **u/Best_Tradition1679**
- **u/AstronomerSenior4236**
- **u/ankle_biter50**

All from the r/feedthebeast launch thread. If you are listed here and would rather not be, say so
and you come straight off.

## Data

The mountain belts are laid out from crops of real ranges: elevation data from the DEM3 set published by
Jonathan de Ferranti at [viewfinderpanoramas.org](http://viewfinderpanoramas.org/dem3.html), built on NASA's
SRTM and other public sources, reproduced here with acknowledgement under the terms given on that site. The
crops and their provenance are listed in `data/fts_geology/dem/README.txt`.

The 30 m crops of Everest, K2 and the Matterhorn (`land30_*`) are produced using Copernicus WorldDEM-30
© DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 provided under COPERNICUS by the European
Union and ESA; all rights reserved. The organisations in charge of the Copernicus programme by law or by
delegation do not incur any liability for any use of the Copernicus WorldDEM-30, and none of them endorses
this mod. Anyone passing the crops on must pass this notice and the Copernicus DEM licence on with them.

## Sounds

Both earthquake sounds are cut from recordings on [Freesound](https://freesound.org), released under
CC0 (public domain):

- The ground rumble: "Earthquake or distant space shuttle rumble" by metrostock99
  ([freesound.org/s/203281](https://freesound.org/s/203281/)).
- The seismograph siren: "2010-01-05 Tornado Siren Test" by thaighaudio
  ([freesound.org/s/121532](https://freesound.org/s/121532/)).

Thank you to both recordists.

The sounds of eruptions, bombs and thunder are played from the game's own recordings; no file of the game is in the mod.

Versions 0.12.0-beta.1 to beta.2 used eight sounds from HBM's Nuclear Tech Mod (the 1.20 port, `hbm_m`) under its
licence, the GNU General Public License v3.0. They are no longer in the mod. Thank you to its authors.

## Built on

- Minecraft Forge, and the MDK it ships with.
- Terralith and Tectonic, whose biomes the tectonic model reads rather than replaces.
- Flowing Fluids and Water Erosion, detected at runtime and deferred to when present.
- Create, Serene Seasons, Tough As Nails, Distant Horizons and Oculus, worked with at runtime when present.
- MixinExtras (MIT), packed inside the jar.

None of these are dependencies. The mod runs on a bare Forge install and always will.
