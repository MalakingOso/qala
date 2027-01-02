# Third-party notices (web shells)

Font binaries and OFL texts ship in `public/fonts/` (copied at scaffold
time; checksums in docs/DESIGN.md 3.2):

- Qala Test (Bold V2 + Medium): the owner's face, an OFL 1.1 fork of
  Faustina with no Reserved Font Name. See `public/fonts/QalaTest-OFL.txt`.
- Faustina (variable wght fallback): OFL 1.1, google/fonts.
  See `public/fonts/Faustina-OFL.txt`.
- DM Mono (Regular + Medium): OFL 1.1, google/fonts, copied from Beamer.
  See `public/fonts/DMMono-OFL.txt`.
- Recursive (variable, wght 300 to 1000, slnt -15 to 0): OFL 1.1, arrowtype/recursive. See `public/fonts/Recursive-OFL.txt`.

Runtime libraries (see `package.json` for versions):

- `lucide-react` (ISC) for all icons. Running uses `sport-shoe`. Icons Lucide
  inherited from Feather are MIT (eleven of them are in the Android set); the
  Android app ships both licence texts in
  `apps/android/app/src/main/assets/licenses/`.
- `@visx/*` (MIT) for every in-app chart.
- `uPlot` (MIT) for dense or zoomable time series.
- `codemirror` + `@codemirror/*` (MIT) for the desktop program editor.
- `react`, `react-dom` (MIT).

Map tiles at runtime come from self-hosted Protomaps PMTiles rendered with
MapLibre GL JS; elevation on the server from USGS 3DEP (public domain), with Copernicus DEM
GLO-30 where 3DEP has no tile. No Google,
no OSM public tile servers.
