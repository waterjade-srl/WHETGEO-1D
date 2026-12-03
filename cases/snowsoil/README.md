# Snow and soil column: user guide

`org.geoframe.whetgeo1d.solvers.SnowSoilSolver1DMain` is the OMS3 component of the GEO2GEO prototype. It models a snowpack on WHETGEO-1D's soil:

- the heat of snow and soil is solved as one system;
- Richards' equation runs under the snow, with frozen soil;
- the snow physics is GEOtop 3.0's in the *fidelity* configuration;
- the *recommended* configuration is the set proposed in the design.

Each `@Execute` advances the column by one step of the forcing.

## Build

The build needs JDK 21 and Maven, and works offline:

```bash
mvn -o -q compile                                   # or: mvn -o test
mvn -o -q dependency:build-classpath -Dmdep.outputFile=target/cp.txt
```

In a git checkout the build writes `git describe --always --dirty --tags` to `target/classes/whetgeo1d-git-version.txt`. This is done by the pom profile `git-version` and becomes the code version in the header of every output.

## Run the example

`synthetic_season/` contains the following:

| File | Content |
|---|---|
| `snowsoil_synthetic_season.sim` | the OMS3 simulation |
| `grid/` | the soil, as WHETGEO-1D CSV inputs: 2 m of sandy loam, 20 cells |
| `data/` | hourly OMS CSV forcing: Ta, RH, wind, global SW, total precipitation |
| `make_inputs.py` | regenerates `data/` |

The run starts on 15 November 2025 and lasts 120 days, at a flat point at 1500 m.

Run it from the repository root. `oms-3.5.12.jar` must come **first** on the classpath, because hm-gears carries an incompatible copy of `oms3.dsl`:

```bash
java -Doms.prj=$PWD/cases/snowsoil/synthetic_season \
     -cp ~/.m2/repository/edu/colostate/omslab/oms/3.5.12/oms-3.5.12.jar:target/classes:$(cat target/cp.txt) \
     oms3.CLI -r cases/snowsoil/synthetic_season/snowsoil_synthetic_season.sim
```

`oms3.CLI` exits with 0 even on an error, so check the log for `>>>> Error`. In `parameter{}`, put negative numbers between parentheses: `"snowsoil.snowThreshold" (-1.0)`.

## Options of SnowSoilSolver1DMain

Names are the component's fields: set them in `parameter{}` as `"snowsoil.<name>"`, and connect the `in...` series in `connect{}`. Enum options are case-insensitive, and spaces and underscores are ignored.

### Configuration

| Option | Default | Meaning |
|---|---|---|
| `configuration` | `recommended` | `fidelity` (GEOtop 3.0 options) or `recommended` |
| `snowThermalConductivity` | by configuration | `Cosenza` (fidelity), `Jordan 1991` (recommended), `Sturm 1997`, ... |
| `stabilityCorrection` | by configuration | `Both`, `Unstable only` (GEOtop `MoninObukhov = 2`), `Stable only`, `Neutral` |
| `maxSnowCells` | 10 / 11 | capacity of snow cells above the soil |
| `alphaSnow` | 1e5 | smoothing of the snow equation of state |
| `skinNode` | by configuration | skin node of the surface balance over snow and bare soil (SURF-1/2), eliminated in the solver: `Geotop` (fidelity: as GEOtop, the step solved again without the skin when it rises above 0 °C over snow), `Capped` (recommended: the skin held at 0 °C over snow, the surplus melts the top cell), `None` (the surface is the top cell; sensitivity) |
| `shortwavePenetration` | by configuration | shortwave absorbed below the snow surface (SNOW-7), with more than one snow cell: `Geotop` (fidelity: k = ρ/3 + 50 m⁻¹ of each cell on the cumulative depth, the rest to the top soil cell, none at the surface), `Visible` (recommended: the near infrared stays in the surface balance; the visible is compounded cell by cell with Crocus's β₁ = max(40, 0.00192 ρ/√d) m⁻¹, d = 0.5 mm, the rest to the top soil cell), `Compounded` (all the net shortwave compounded cell by cell with GEOtop's k; does not converge in the time step at hourly steps under the 2 cm surface cell), `None` (all at the surface) |
| `windHeight`, `temperatureHeight` | 2, 2 m | measurement heights |
| `groundAlbedo` | 0.2 | albedo of the soil under thin snow |
| `geotopSnowParameters` | empty | fidelity runs: GEOtop snow keywords, `Keyword=value` separated by commas. It also brings GEOtop's layering, compaction and percolation |
| `heatTolerance`, `heatMaxIterations`, `heatPicardIterations` | 1e-3 J m⁻², 50, 1 | Newton settings of the heat step |
| `soilWaterMode` | `Richards` | `Richards`, or `Fixed`: suction fixed at its initial value, heat only (GEOtop `WaterBalance = 0`); the water leaving the pack is then only reported |

### Site

`latitude` and `longitude` [deg], `standardTime` (offset of local standard time from UTC [h], used only for the sun), `elevation` [m].

### Snow surface of the site

Each option replaces the value of the configuration and leaves the rest of it as it is: a recommended run with a site's own albedo stays a recommended run. Not given (NaN): the configuration's value.

| Option | Unit | GEOtop keyword | Configuration's value |
|---|---|---|---|
| `snowFreshAlbedoVis` | – | `FreshSnowReflVis` | 0.9 |
| `snowFreshAlbedoNir` | – | `FreshSnowReflNIR` | 0.65 |
| `snowRoughness` | m | `SnowRoughness` (mm) | 1e-4 m |
| `snowEmissivity` | – | `SnowEmissiv` | 0.98 |
| `snowfallToRestoreAlbedo` | mm | `MinPrecToRestoreFreshSnowAlbedo` | 10 mm |

The values can also come from the case: the table `snow_surface` of the case GeoPackage, written by `tools/geotop2case` from the keywords a GEOtop run gives. Precedence, from the strongest: these options, `geotopSnowParameters`, the case's `snow_surface`, the configuration.

### Soil grid

- `soilGridFile` takes one of:
  - a WHETGEO-1D GeoPackage;
  - a NetCDF grid (`ReadNetCDFHeatDiffusionGrid1D`);
  - a folder of WHETGEO-1D CSV inputs: `grid_geometry.csv`, `initial_condition.csv`, `swrc_parameters.csv`, `swrc_parameter_types.csv`.
- Alternatively, connect the grid arrays as for the other WHETGEO-1D solvers (`z`, `spaceDeltaZ`, `controlVolume`, `psiIC`, `temperature`, ids, parameter arrays).
- Positions are in η: zero at the soil surface, negative downwards.
- Zero-thickness (pond) cells are not accepted.
- Soil closures:
  - heat: `typeClosureEquation`, `typeEquationState` and `typeThermalConductivity`, by default the freezing soil (`Van Genuchten Dall Amico`, `FreezingSoilInternalEnergy`, `Cosenza`), and `interfaceThermalConductivityModel`;
  - water: `typeWaterClosureEquation`, `typeWaterEquationState`, `typeUHCModel`, `typeUHCTemperatureModel` and `interfaceHydraulicConductivityModel` (empty by default: `GEOtop` in fidelity, the upwind cell capped by the saturated conductivities with ice; `max` in recommended);
  - Richards settings: `waterNewtonTolerance`, `waterMaxIterations`, `waterMaxSubstep`;
  - `iceImpedance` (7, as GEOtop);
  - `thermalConductivityWater` (0.6; GEOtop uses 0.567).

### Forcing

Each forcing is an OMS time series (`HashMap<Integer,double[]>`, keyed by `stationID`). The value applies to the step that **ends** at `inCurrentDate` (UTC). `-9999` means missing. `tTimeStep` is the step length [s].

| Input | Unit | If missing |
|---|---|---|
| `inAirTemperature` | °C | required |
| `inRelativeHumidity` | % | required |
| `inWindSpeed` | m s⁻¹ | required |
| `inPressure` | Pa | GEOtop's standard atmosphere at `elevation`, P = 101325 e^(−z/8500) |
| `inShortwaveDirect` + `inShortwaveDiffuse` | W m⁻² | `inShortwaveGlobal`, split into beam and diffuse as GEOtop (Erbs, from the cloud transmissivity) |
| `inLongwaveIn` | W m⁻² | GEOtop's estimate (see below) |
| `inCloudTransmissivity` | – | used by the longwave estimate if given; with no shortwave at all, the shortwave is GEOtop's clear sky times τ_c (as GEOtop with a `CloudTrans` column and no radiation) |
| `inRainfall` + `inSnowfall` | mm per step | `inPrecipitation` split by `precipitationPartition` |
| `inPrecipitationTemperature` | °C | wet-bulb temperature (recommended only; fidelity ignores it) |

How the longwave is estimated when it is missing:

- ε_a = ε_clear τ_c + 1 − τ_c.
- ε_clear comes from `clearSkyEmissivity`; the default `Dilley OBrien 1998` is GEOtop's default. GEOtop's `LWinParameterization` 1–9 are all available; `Konzelmann 1994` (7) uses GEOtop's default coefficients k1 = 0.484, k2 = 8.
- τ_c is the measured shortwave over Iqbal's clear sky, averaged over the daylight steps of the last 24 h and held through the night.
- This average is causal, so it differs from GEOtop's series. GEOtop's exact series is `DailyCloudiness.geotopSeries`; precompute it and pass it as `inCloudTransmissivity` if you need it.
- Before the first daylight step, τ_c = `defaultCloudTransmissivity`.

Precipitation split (`precipitationPartition`):

- `Geotop Linear`, with `rainThreshold` 3 °C and `snowThreshold` −1 °C;
- `Kavetski`, as RainSnowSep, with `kavetskiMeltingTemperature` and `kavetskiSmoothing`.

Correction factors of rain and snow: not in the column. They correct the under-catch of in-situ gauges (mostly snow in wind), so they belong to the gauge data, not to the physics of the column, and do not apply to reanalyses or to data already corrected. Since the factor depends on the phase, the correction goes with the split, upstream of the column: give the column `inRainfall` and `inSnowfall` already split and corrected. `GeotopForcingFiles` does it from a GEOtop run, with `rainCorrection` and `snowCorrection` in its `forcing.properties` (GEOtop's `RainCorrFactor` and `SnowCorrFactor`).

Fidelity path: feed GEOtop's hourly point output to the component:

- rain and snow, already split;
- Ta, RH, wind, pressure;
- SW beam and diffuse, LW in;
- `Tsurface` as a Dirichlet bare-soil top.

### Boundary conditions (COL-6)

Every value is either a constant (`...Value`) or a time series (`in...`). Where both are given, the series wins, and a missing value in the series falls back to the constant.

| Where | Option | Choices | Value |
|---|---|---|---|
| heat, top of the snow | `snowTopType` | `Surface Energy Balance` (default), `Dirichlet`, `Neumann` | `snowTopValue` / `inSnowTopBC`: °C (capped at 0 °C over snow) or W m⁻² into the snow |
| heat, top of bare soil | `bareSoilTopType` | `Bulk Transfer` (default, h (Ta − T_top) with h = `bareSoilTransfer`), `Dirichlet`, `Neumann`, `Energy Balance` (GEOtop 3.0's bare-soil balance through the skin node of `skinNode`: `groundAlbedo`/`groundAlbedoNearInfrared` dry, `groundAlbedoWet`/`groundAlbedoNearInfraredWet` saturated, `soilEmissivity` 0.96, `soilRoughness` 0.01 m; latent heat of the evaporation given in `inEvaporation`) | `bareSoilTopValue` / `inTopBC`: °C or W m⁻² into the soil |
| heat, bottom | `bottomBCType` | `Bottom No Gradient` (default), `Bottom Dirichlet`, `Bottom Neumann` | `bottomBCValue` / `inBottomBC`: °C or W m⁻² into the column |
| water, bottom | `soilWaterBottomType` | `Bottom Free Drainage` (default), `Bottom Impervious`, `Bottom Dirichlet`, `Bottom Neumann` | `soilWaterBottomValue` / `inSoilWaterBottomBC`: ψ [m] for Dirichlet, inflow [m s⁻¹] for Neumann |

The top of Richards is the water leaving the pack, or the rain on bare soil. It switches to saturation (Dirichlet) when the soil cannot take the water.

### Step control, restart, resume (SOL-5, ARCH-5)

| Option | Default | Meaning |
|---|---|---|
| `maxHalvings` | 4 | a step that is rejected is rolled back and covered by halved sub-steps, up to this many times |
| `onNonConvergence` | `Stop` | `Stop`, or `Flag` (accept the finest sub-step, marked degraded in the diagnostics) |
| `restartPath`, `restartInterval` [s] | none | write `snowsoil_restart_<t>.bin` and `snowsoil_restart_<t>.forcing` every interval (t = seconds since 1970, UTC) |
| `resumeFrom` | none | the `.bin` to carry on from; the `.forcing` file must sit beside it, and the configuration must be the same |

With `Stop`, a step that fails at the finest sub-step stops the run:

- the state of the last accepted step is written as the same `.bin` + `.forcing` pair to `restartPath`, or to `outputPath` if `restartPath` is not set;
- the rejections of the run are written to `snowsoil_rejections_<t>.txt`;
- the writers are closed, so the outputs up to that step are complete;
- the error message says where the state is.

A run resumed from that state continues exactly as the continuous run would have.

To restart a run, start the readers one step after `t`, and set `resumeFrom` to the `.bin` file.

The same states make the spin-up, as GEOtop's: a period run N times, each from the state the previous one ended with, then the run from the last one (`cases/snowsoil/canada_ntgs/spinup.sh`). A resumed run takes its time from the forcing, not from the state, so the period repeated can start again from its first date.

## From geotop.inpts

Where the keywords of a GEOtop 3.0 point run go. `tools/geotop2case` writes the static part into the case GeoPackage; `GeotopForcingFiles` (or `geotop2case --series`) writes the meteorological series.

| GEOtop keywords | WHETGEO-1D |
|---|---|
| `Latitude`, `Longitude`, `StandardTimeSimulation`, `PointElevation`, `PointSlope`, `PointAspect`, `HorizonPointFile`, sky view factor | case `points` and `horizon`, or `latitude`, `longitude`, `standardTime`, `elevation`, `slope`, `skyViewFactor`; the shortwave on the slope from `TerrainShortwaveMain` |
| `MeteoStationWindVelocitySensorHeight`, `MeteoStationTemperatureSensorHeight` | case `points`, or `windHeight`, `temperatureHeight` |
| `SoilParFile` and the soil keywords, `InitWaterTableDepth`, `InitSoilPressure`, `InitSoilTemp` | case soil tables and `initial_condition` |
| `InitSWE`, `InitSnowDensity`, `InitSnowTemp`, `InitSnowAge` | case `snow_initial` |
| `FreshSnowReflVis`, `FreshSnowReflNIR`, `SnowRoughness`, `SnowEmissiv`, `MinPrecToRestoreFreshSnowAlbedo` | the options of *Snow surface of the site*, or case `snow_surface` |
| `AlbExtParSnow`, `SnowAgingCoeffVis/NIR`, `IrriducibleWatSatSnow`, `MaxSnowPorosity`, `DrySnowDefRate`, `WetSnowDefRate`, `SnowDensityCutoff`, `SnowViscosity`, `MaxWaterEqSnowLayerContent`, `SWEbottom`, `SWEtop`, `MaxSnowLayersMiddle`, `SoilRoughness` and `ThresSnowSoilRough` under thin snow | `geotopSnowParameters` (fidelity runs; it brings GEOtop's layering, compaction and percolation) |
| `ThresTempRain`, `ThresTempSnow` | `rainThreshold`, `snowThreshold` (`Geotop Linear`) |
| `RainCorrFactor`, `SnowCorrFactor` | not in the column: `rainCorrection`, `snowCorrection` of `GeotopForcingFiles`, for gauge data |
| `LWinParameterization` | `clearSkyEmissivity` |
| `MoninObukhov` | `stabilityCorrection` |
| `WaterBalance = 0` | `soilWaterMode = Fixed` |
| `SoilAlbVisDry`, `SoilAlbNIRDry`, `SoilAlbVisWet`, `SoilAlbNIRWet`, `SoilEmissiv`, `SoilRoughness` | `groundAlbedo`, `groundAlbedoNearInfrared`, `groundAlbedoWet`, `groundAlbedoNearInfraredWet`, `soilEmissivity`, `soilRoughness` |
| `MeteoFile` and its headers | OMS series (`GeotopForcingFiles`, `geotop2case --series`) |
| `InitDateDDMMYYYYhhmm`, `EndDateDDMMYYYYhhmm`, `TimeStepEnergyAndWater` | dates of the readers in the .sim, `tTimeStep` |

Not ported: vegetation and interception of snow, glaciers, distributed runs and lateral flow, lapse rates of the meteorological variables, outputs at chosen depths (the outputs are on the cells), the dew point in the precipitation split (`DewTempOrNormTemp`).

## Outputs

With `outputPath` set, the component writes to that folder:

- `snowsoil.nc`, in NetCDF. It holds:
  - the snow cells in η, with a variable number of cells: thickness, density, temperature, ice, liquid water, internal energy;
  - the soil profiles: T, ψ, θ, θ_ice, water fluxes;
  - the point quantities written to `point.csv`.
- GEOtop-like CSV files:
  - `point.csv`, with the same quantities as GEOtop's `point` output;
  - soil profiles: `soilTz.csv` (temperature at the end of the record), `soilTzav.csv` (mean over the record, as GEOtop's `SoilAveragedTempProfileFile`), `psiz.csv`, `thetaliq.csv`, `thetaice.csv`;
  - snow layers: `snowT.csv`, `snowDepth.csv`, `snowLiq.csv`, `snowIce.csv`.

`outputInterval` [s] aggregates the records as GEOtop's `DtPlotPoint` does; 0 writes every step.

Every output starts with the run header:

- the code version (`codeVersion` overrides it);
- the configuration;
- the SHA-256 of the soil grid files and of the files listed in `inputFiles` (comma-separated);
- the soil grid.

To read the outputs, open `Jupyter_Notebook/5_WHETGEO1D_SnowSoil_Outputs.ipynb`. Its helpers are in `Jupyter_Notebook/WHETGEO1D_SnowSoilOutputs.py`: `read_netcdf`, `read_header`, `read_csv`, `plot_snow_cells`, `plot_soil_profile`.

For chaining with other components, the main results are also `@Out` fields: `outSnowWaterEquivalent`, `outSnowDepth`, `outSnowCells`, `outSurfaceTemperature`, `outSoilTemperature`, `outSoilSuction`, `outSoilIce`, `outSoilInput`, `outRainfall`, `outSnowfall`, `outPressure`, `outLongwaveIn`, `outCloudTransmissivity`, `outStepResult`, `outRunHeader` and `outRunDiagnostics`; for GEOET, `outBareSoilNetRadiation` and `outSoilHeatFlux` (see *With other GEOframe components*).

The component prints every rejected step (`snowsoil: heat not accepted at t = ...`) and, at the end, a summary line: steps, accepted solver steps, rejected, degraded.

## With other GEOframe components

The column runs in a `.sim` next to GEOframe components; what has been tried so far (October 2026):

- **GEOET, soil evaporation (LINK-2): works.** `cases/snowsoil/arf_1d/snowsoil_arf_1d_geoet.sim` and `run_geoet.sh`.
  - GEOET's `PMEvaporationFromSoilSolverMain` gives `outEvaporation` (via `OutputWriterMain`) to `inEvaporation`.
  - The column gives GEOET the net radiation and the heat flux into the soil of the bare soil, through a `feedback` connection (the previous step): `outBareSoilNetRadiation`, `outSoilHeatFlux`, GEOframe series keyed by `stationID`, −9999 under snow.
  - GEOET has to be compiled against this project's GeoTools 34; `run_geoet.sh` does it with three renamed imports.
  - GEOET is hourly only: its Penman–Monteith coefficient is right only for steps of exactly 3600 s.
- **Shortwave on the terrain of a station (LINK-1, LINK-4): `TerrainShortwaveMain`**, in this project, upstream of the column. Example: `friuli/snowsoil_friuli_terrain.sim` and `run_terrain.sh`, the operational run of the Friuli case.
  - **Static inputs:** a case GeoPackage (`caseFile`, `CaseGeoPackage`): points with slope, aspect, sky view factor and sensor heights, a horizon per point, the soil profiles and initial conditions, one row per 1D run in `columns`. The column takes its row with `caseColumn`. Without a GeoPackage the component also takes a station shapefile and a horizon OMS table, and the column its parameters.
  - **Choices of a run** on the same case: `caseGrid`, a named grid of the soil (0: the K cells per layer of `soil_layers`), and `caseInitialCondition`, the soil profile and the initial snow (0: the column's). Grids and initial snow are added with `tools/caseedit`; the grids are built by GEOframe's `WHETGEO1D_GridCreator`. The run header records both, and the initial snow as mass, energy and age.
  - **Initial snow:** one layer as GEOtop's `InitSWE`, `InitSnowDensity`, `InitSnowTemp`, `InitSnowAge` (written by `geotop2case`), or layers from a pit. The model turns them into its cells with the restratification of the configuration, conserving mass and energy (`InitialSnowpack`).
  - **Check:** `java -cp target/classes:$(cat target/cp.txt) org.geoframe.whetgeo1d.io.snowsoil.CaseGeoPackage case.gpkg` lists what does not hold together (columns, coverage of the initial condition, parameters, grids, initial snow).
  - **Time series:** air temperature, humidity, pressure, and the cloud transmissivity or the measured global shortwave on the horizontal.
  - **What it computes,** as GEOtop 3.0 for a point:
    - Iqbal's clear sky times τ_c, split with Erbs;
    - the beam on the slope, with the longitude in the solar hour, zero in the shadow of the horizon;
    - the diffuse times V;
    - the cosine of the snow albedo.

    Its outputs `outShortwaveDirect`, `outShortwaveDiffuse`, `outCosIncidence` and `outCloudTransmissivity` go to the column's inputs of the same name.
  - **Low sun.** With a measured global shortwave and the sun too low for a τ_c, the measurement goes to the diffuse. GEOtop instead takes the clear sky times its daily τ_c there, so the season's diffuse differs by about 3 % on Matsch_P2_Ref_007; the beam is the same.
  - **Geometry.** Always the one of the point: slope, aspect, horizon and V. V is computed from the horizon and the slope (`Horizon.skyViewFactor`, Dozier and Frew 1990) where the file has none. A run in other conditions (flat, say) is another case, not an option.
  - **Forcing sets.** The series are keyed by point (`value_<point id>`), as GEOframe's by station. A place driven by several forcing sets (two reanalyses) is one point with a column per set; the column names its set in `columns.forcing`, and each set has its own tables (`tools/geotop2case --forcing`).
- **ShortWaveRadiationBalance of GEOframe: not linked.** The point case runs on the Friuli DEM once ported to the current hortonmachine (imports, two calls, a `TOWGS84` in the `.prj`). It lacks what `TerrainShortwaveMain` does:
  - a cloud transmissivity on a slope (it gives only the clear sky);
  - the longitude in the hour angle;
  - the cosine of incidence.

  Bringing these into it is the proposal for GEOframe (LINK-1).

## Cases

- `synthetic_season/`: the synthetic season of the example above.
- `friuli/`: the example from station data, explained in its `README.md`; its data are shared separately (`README.md`, Getting the data). Four stations of the Friuli Venezia Giulia network, 1 November 2025 – 1 May 2026, recommended configuration, heat only, against the observed snow depth (VAL-3). `make_inputs.py` writes the forcing from the SMET files of the MobyGIS-GEOtop run, `run_all.sh` runs the four stations (`-Dstation=n` in the `.sim`), `friuli_comparison.ipynb` compares with the observations, GEOtop 3.0 and MobyGIS (`compare.py`). On the terrain of the stations: `run_terrain.sh` (operational, GEOframe inputs) and `run_topography.sh` (GEOtop 3.0's forcing, for the attribution of each terrain term, `compare.py --terrain`).
- `matsch_p2_ref_007/`: GEOtop 3.0's official 1D test (case GeoPackage: `make_case.sh`), fidelity against GEOtop with the approved VAL-1 tolerances; notebook `Jupyter_Notebook/6_Matsch_P2_Ref_007_Fidelity.ipynb`.
- `canada_ntgs/`: the NTGS1/NTGS2 boreholes, ERA5 and JRA-3Q, fidelity, heat only, against GEOtop 3.0; its inputs are shared separately; notebook `Jupyter_Notebook/7_Canada_NTGS_Fidelity.ipynb`.
- `arf_1d/`: one season of GEOtop's ARF_1D (case GeoPackage: `make_case.sh`), the snow regression of `tools/snow_regression.sh`, and the run with GEOET's soil evaporation (`run_geoet.sh`).
