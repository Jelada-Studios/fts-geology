Real mountain ground
====================

The .dem files beside this one are crops of real ranges, taken from the DEM3 elevation data published by
Jonathan de Ferranti at viewfinderpanoramas.org, which is itself built on NASA's SRTM and on other public
sources. The site allows reproduction with acknowledgement and a link:

    http://viewfinderpanoramas.org/dem3.html

Each crop is 43 by 29 km of ground, resampled to a 90 m grid with the range's trend along its long side, and
stored as metres above sea level with a fixed amount taken off (see the header). The mod lays a mountain belt
out from them at true scale: twenty-five metres to the block in the normal world, ten in the tall one.

    alps_*      the Alps: Oetztal, Bernina, Valais, Bernese Oberland, Mont Blanc
    cauc_*      the Caucasus: Bezengi, Svaneti, Kazbek
    him_*       the Himalaya: Manaslu, Langtang, Cho Oyu
    kara_*      the Karakoram: Baltoro, Nanga Parbat
    app_*       the Appalachians: Valley and Ridge, Blue Ridge, New River
    land_*      the named mountains, each laid down once in the tall world: Everest, K2, the Matterhorn
    land30_*    the same three mountains on a 30 m grid, for worlds made from world revision 41 on

The land30_* crops cover the same ground as the land_* ones, resampled to a 30 m grid from the Copernicus DEM
GLO-30 (the public 30 m release, read from the copy the European Space Agency publishes as open data on AWS).
They are:

    produced using Copernicus WorldDEM-30 (c) DLR e.V. 2010-2014 and (c) Airbus Defence and Space GmbH
    2014-2018 provided under COPERNICUS by the European Union and ESA; all rights reserved

The organisations in charge of the Copernicus programme by law or by delegation do not incur any liability for
any use of the Copernicus WorldDEM-30. Neither they nor the data's producers endorse this mod. Anyone passing
these crops on, in this mod or taken out of it, must pass on this notice with them, and the licence they come
under: the Copernicus DEM licence for the GLO-30 public release (https://spacedata.copernicus.eu/, "Copernicus
DEM - Global and European Digital Elevation Model").

Format: int magic "FTDD", short version, short width, short height, short metres per pixel, short shift,
then a deflated stream of big-endian shorts, each row given as its first value and then deltas.
