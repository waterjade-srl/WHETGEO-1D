/*
 * GNU GPL v3 License
 *
 * Copyright 2026 WHETGEO-1D contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.geoframe.whetgeo1d.solvers;

import static org.geoframe.whetgeo1d.snow.SnowConstants.MELTING_TEMPERATURE;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.geoframe.closureequation.closureequation.Parameters;
import org.geoframe.whetgeo1d.core.boundaryconditions.IBoundaryCondition.DiffusionBoundaryConditionType;
import org.geoframe.whetgeo1d.core.boundaryconditions.IBoundaryCondition.RichardsBoundaryConditionType;
import org.geoframe.whetgeo1d.core.snowsoil.ColumnBalance;
import org.geoframe.whetgeo1d.core.snowsoil.IceAwareRetention;
import org.geoframe.whetgeo1d.core.snowsoil.InitialSnowpack;
import org.geoframe.whetgeo1d.core.snowsoil.NewtonSettings;
import org.geoframe.whetgeo1d.core.snowsoil.SnowHeatProperties;
import org.geoframe.whetgeo1d.core.snowsoil.RunDiagnostics;
import org.geoframe.whetgeo1d.core.snowsoil.SnowProcesses;
import org.geoframe.whetgeo1d.core.snowsoil.SnowSurfaceParameters;
import org.geoframe.whetgeo1d.core.snowsoil.SnowSoilRestart;
import org.geoframe.whetgeo1d.core.snowsoil.ThinSnow;
import org.geoframe.whetgeo1d.snow.GeotopCompaction;
import org.geoframe.whetgeo1d.core.snowsoil.StepNotConvergedException;
import org.geoframe.whetgeo1d.core.snowsoil.StepRejection;
import org.geoframe.whetgeo1d.core.snowsoil.SnowSoilSolver;
import org.geoframe.whetgeo1d.core.snowsoil.SnowSoilStepResult;
import org.geoframe.whetgeo1d.core.snowsoil.SoilHeatSetup;
import org.geoframe.whetgeo1d.core.snowsoil.SoilWaterProperties;
import org.geoframe.whetgeo1d.core.snowsoil.StepControlSettings;
import org.geoframe.whetgeo1d.core.snowsoil.StepControlSettings.FailurePolicy;
import org.geoframe.whetgeo1d.core.snowsoil.StepController;
import org.geoframe.whetgeo1d.core.snowsoil.StepForcing;
import org.geoframe.whetgeo1d.core.snowsoil.TopBoundary;
import org.geoframe.whetgeo1d.core.snowsoil.forcing.CloudTransmissivity;
import org.geoframe.whetgeo1d.core.snowsoil.forcing.DailyCloudiness;
import org.geoframe.whetgeo1d.core.snowsoil.forcing.IncomingLongwave;
import org.geoframe.whetgeo1d.core.snowsoil.fidelity.GeotopSnowParameters;
import org.geoframe.whetgeo1d.core.snowsoil.BareSoilEnergyBalance;
import org.geoframe.whetgeo1d.core.snowsoil.ShortwavePenetration;
import org.geoframe.whetgeo1d.core.snowsoil.SkinNode;
import org.geoframe.whetgeo1d.core.snowsoil.SoilWaterDriver;
import org.geoframe.whetgeo1d.core.snowsoil.forcing.PrecipitationPartition;
import org.geoframe.whetgeo1d.core.snowsoil.forcing.SolarGeometry;
import org.geoframe.whetgeo1d.core.snowsoil.forcing.StandardAtmosphere;
import org.geoframe.whetgeo1d.core.utils.EnumUtils;
import org.geoframe.whetgeo1d.io.snowsoil.CaseGeoPackage;
import org.geoframe.whetgeo1d.io.snowsoil.OutputOptions;
import org.geoframe.whetgeo1d.io.snowsoil.RunHeader;
import org.geoframe.whetgeo1d.io.snowsoil.SnowSoilCsvWriter;
import org.geoframe.whetgeo1d.io.snowsoil.SnowSoilNetcdfWriter;
import org.geoframe.whetgeo1d.io.snowsoil.SnowSoilOutputWriter;
import org.geoframe.whetgeo1d.io.snowsoil.SoilGridInputs;
import org.geoframe.whetgeo1d.io.snowsoil.SoilWaterContent;
import org.geoframe.whetgeo1d.snow.GradedThicknessRestratification;
import org.geoframe.whetgeo1d.snow.MassCriterionRestratification;
import org.geoframe.whetgeo1d.snow.SnowEquationOfState;
import org.geoframe.whetgeo1d.snow.SnowThermalConductivity;
import org.geoframe.whetgeo1d.snow.surface.MoninObukhov;
import org.geoframe.whetgeo1d.snow.surface.StabilityCorrection;
import org.geoframe.whetgeo1d.snow.surface.SurfaceFluxes;
import org.geoframe.whetgeo1d.snow.surface.SurfaceForcing;
import org.hortonmachine.gears.libs.modules.HMModel;

import oms3.annotations.Author;
import oms3.annotations.Bibliography;
import oms3.annotations.Description;
import oms3.annotations.Documentation;
import oms3.annotations.Execute;
import oms3.annotations.Finalize;
import oms3.annotations.In;
import oms3.annotations.Keywords;
import oms3.annotations.License;
import oms3.annotations.Out;
import oms3.annotations.Range;
import oms3.annotations.Unit;

/**
 * OMS3 component of the snow+soil column (GEO2GEO prototype, phase 1.1): one
 * {@link SnowSoilSolver} driven by GEOframe time series, one step per
 * {@code @Execute}.
 *
 * <p>
 * <b>Configuration</b> (ARCH-6, PRI-1). {@code configuration} picks one of the
 * two default sets, {@code fidelity} (GEOtop 3.0 options,
 * {@link SnowProcesses#geotop}) or {@code recommended}
 * ({@link SnowProcesses#recommended}); the few options exposed here
 * (conductivity of the snow, stability correction, capacity of snow cells,
 * measurement heights) are read as strings from the .sim and turned into the
 * enums and immutable records of the snow library, where the snow parameters
 * live. Nothing goes into ClosureEquation's {@code Parameters}, which holds the
 * soil only.
 *
 * <p>
 * <b>Soil grid</b> (ARCH-5, COL-3). The soil comes from WHETGEO-1D's inputs:
 * either the arrays of the grid readers connected as in the other WHETGEO-1D
 * solvers ({@code z}, {@code spaceDeltaZ}, {@code controlVolume},
 * {@code psiIC}, {@code temperature}, the ids and the parameter arrays), or a
 * path in {@code soilGridFile} to a GeoPackage, a NetCDF grid or a folder of
 * WHETGEO-1D's CSV inputs ({@link SoilGridInputs}). Positions are in η, zero
 * at the soil surface; the solver's z is built once, here. The column reserves
 * {@code maxSnowCells} cells above the soil (default 10 in fidelity, 11 in
 * recommended, COL-3, SNOW-1).
 *
 * <p>
 * <b>Forcing</b> (LINK-1, SNOW-5), as GEOframe OMS time series
 * ({@code HashMap<Integer, double[]>} keyed by {@code stationID}), each value
 * the one of the step that ends at {@code inCurrentDate} (UTC, as the OMS
 * readers give it); -9999 and NaN mean missing:
 *
 * <ul>
 * <li>air temperature [°C], relative humidity [%], wind speed [m s-1] —
 * required;</li>
 * <li>pressure [Pa]; where missing, the standard atmosphere at
 * {@code elevation} ({@link StandardAtmosphere});</li>
 * <li>shortwave on the horizontal [W m-2], either beam and diffuse, or
 * global, split into beam and diffuse with Erbs' diffuse fraction of
 * τ<sub>c</sub> τ<sub>atm</sub> as GEOtop ({@link CloudTransmissivity}); with
 * no shortwave at all but a cloud transmissivity {@code inCloudTransmissivity},
 * the clear-sky shortwave of GEOtop times τ<sub>c</sub> (clamped to [0, 1]),
 * split the same way, as GEOtop does with a {@code CloudTrans} column and no
 * radiation ({@code find_actual_cloudiness}, {@code radiation.cc:1065-1154};
 * {@code shortwave_radiation}, {@code radiation.cc:320-356});</li>
 * <li>incoming longwave [W m-2]; where missing, estimated as GEOtop from the
 * air and the averaged cloud transmissivity ({@link IncomingLongwave}), which
 * is taken from {@code inCloudTransmissivity} [-] if given, otherwise from the
 * measured shortwave with the causal daily mean of
 * {@link DailyCloudiness.Running};</li>
 * <li>precipitation [mm in the step]: rain and snow already split
 * ({@code inRainfall}, {@code inSnowfall}), or the total ({@code inPrecipitation})
 * split by {@code precipitationPartition} on the air temperature
 * ({@link PrecipitationPartition});</li>
 * <li>precipitation temperature [°C], optional: it replaces the wet bulb in
 * the recommended configuration (SNOW-5).</li>
 * </ul>
 *
 * The fidelity path of DN-14 (forcing from GEOtop's hourly point output) is
 * this same component fed with GEOtop's columns: rain and snow split,
 * T<sub>a</sub>, RH, wind, pressure, SW beam and diffuse, LW in, and GEOtop's
 * {@code Tsurface} as a Dirichlet bare-soil top.
 *
 * <p>
 * <b>Boundary conditions</b> (COL-6). Heat, top: with snow on the ground the
 * surface energy balance of the snow library; without snow the bare-soil top
 * chosen by {@code bareSoilTopType}: {@code Dirichlet} (soil surface
 * temperature [°C]), {@code Neumann} (flux into the soil [W m-2]) or
 * {@code BulkTransfer}, h (T<sub>a</sub> - T<sub>top</sub>) with
 * h = {@code bareSoilTransfer}. Heat, bottom: {@code Bottom Dirichlet}
 * [°C], {@code Bottom Neumann} [W m-2, positive into the column] or
 * {@code Bottom No Gradient}. Water: the top of Richards is the water leaving
 * the pack, or the rain on bare soil, switching to Dirichlet at saturation
 * ({@code SoilWaterDriver}); the bottom is any of WHETGEO-1D's Richards
 * conditions ({@code soilWaterBottomType}), its value as in
 * {@code RichardsSolver1D}. Every value is a constant ({@code ...Value}) or
 * a time series ({@code in...}), the series winning where it has a value.
 *
 * <p>
 * <b>Heat-only mode.</b> {@code soilWaterMode = Fixed} keeps the suction of
 * the soil at its initial value (no Richards), as GEOtop with
 * {@code WaterBalance = 0}; the water leaving the pack is then only reported.
 *
 * <p>
 * <b>Outputs.</b> Each step goes to every {@link SnowSoilOutputWriter} of
 * {@link #createWriters()}, after a {@link RunHeader} with the code version,
 * the configuration, SHA-256 of the input files and the soil grid (VAL-7). The
 * main scalars and profiles are also {@code @Out} fields, for chaining. With
 * an {@code outputPath} and no writers given, the NetCDF file and the
 * GEOtop-like CSV files go there, one record every {@code outputInterval}.
 *
 * <p>
 * <b>Step control and restart</b> (SOL-5, ARCH-5). The column is stepped
 * only through a {@link StepController}: a step that does not converge is
 * rolled back and covered by halved sub-steps, up to {@code maxHalvings};
 * {@code onNonConvergence} says what happens beyond. Every
 * {@code restartInterval} seconds the state goes to {@code restartPath}, the
 * solver's state in {@code snowsoil_restart_<t>.bin} and the component's
 * (the running daily cloud transmissivity) in {@code .forcing} beside it;
 * {@code resumeFrom} carries a run on from such a state, bit for bit, with
 * the same configuration (checked through its hash).
 *
 * <p>
 * <b>Terrain.</b> {@code skyViewFactor} V scales the estimated diffuse
 * shortwave and sky longwave, and the surface emission to the sky; (1 - V) of
 * the shortwave the surface reflected in the previous step comes back as
 * diffuse, as GEOtop with {@code Surroundings = 0}. {@code slope} counts the
 * precipitation per unit area of the slope and reduces the overburden of the
 * compaction. The beam on the slope, the diffuse and the cosine are not
 * computed here: they come as inputs ({@code inShortwaveDirect},
 * {@code inShortwaveDiffuse}, {@code inCosIncidence}) from
 * {@link TerrainShortwaveMain} (cases/snowsoil/friuli/run_terrain.sh).
 *
 * <p>
 * Not here: evapotranspiration sinks from GEOET, an initial snowpack.
 */
@Description("Snow and soil column: snowpack on WHETGEO-1D's soil, heat of snow and soil as one system, Richards and frozen soil, GEOtop 3.0 physics in the fidelity configuration.")
@Documentation("")
@Author(name = "WHETGEO-1D contributors (GEO2GEO)", contact = "")
@Keywords("Snow, Frozen soil, Heat diffusion, Richards, Surface energy balance, GEOtop")
@Bibliography("Casulli and Zanolli (2010), Endrizzi et al. (2014), Tubini et al. (2021)")
@License("General Public License Version 3 (GPLv3)")
public class SnowSoilSolver1DMain extends HMModel {

	/** The two default sets of the snow library (PRI-1). */
	public enum Configuration {
		FIDELITY, RECOMMENDED
	}

	/** Water in the soil. */
	public enum SoilWaterMode {
		/** Richards under the snow, frozen soil included. */
		RICHARDS,
		/** Suction fixed at its initial value: heat only, GEOtop's WaterBalance = 0. */
		FIXED
	}

	/** Heat condition at the top of the soil when there is no snow. */
	public enum BareSoilTop {
		/** Imposed soil-surface temperature [°C]. */
		DIRICHLET,
		/** Imposed flux into the soil [W m-2]. */
		NEUMANN,
		/** h (T_a - T_top), linearised with derivative -h. */
		BULK_TRANSFER,
		/**
		 * The energy balance of the bare soil ({@link BareSoilEnergyBalance}):
		 * shortwave with the soil albedo, longwave with the soil emissivity,
		 * sensible heat with the soil roughness, and the latent heat of the
		 * evaporation given in {@code inEvaporation}.
		 */
		ENERGY_BALANCE
	}

	/** Heat condition at the top of the snow (COL-6). */
	public enum SnowTop {
		/** The surface energy balance of the snow library, the normal case. */
		SURFACE_ENERGY_BALANCE,
		/** Imposed snow-surface temperature [°C], capped at 0 °C. */
		DIRICHLET,
		/** Imposed flux into the snow [W m-2]. */
		NEUMANN
	}

	/** How total precipitation is split. */
	public enum Partition {
		/** GEOtop's linear ramp between T_snow and T_rain. */
		GEOTOP_LINEAR,
		/** Kavetski et al. (2006), as RainSnowSep. */
		KAVETSKI
	}

	private static final double NODATA = -9999.0;
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

	/*
	 * CONFIGURATION
	 */
	@Description("Default set of the snow library: fidelity (GEOtop 3.0) or recommended.")
	@In
	public String configuration = "recommended";

	@Description("Snow thermal conductivity (Cosenza, Sturm 1997, Jordan 1991, ...); empty: Cosenza in fidelity, Jordan 1991 in recommended.")
	@In
	public String snowThermalConductivity = "";

	@Description("Conductance of the snow faces (SNOW-3): Harmonic Mean or Geotop Mean Of Arguments; empty: GEOtop's in fidelity, harmonic in recommended.")
	@In
	public String faceConductance = "";

	@Description("Thin-snow regime (GEOtop's soil roughness and emissivity under a thin pack): Geotop or None; empty: GEOtop's in fidelity, none in recommended. For sensitivity runs.")
	@In
	public String thinSnowRegime = "";

	@Description("Porosity cap of the compaction (SNOW-6): Geotop (rho_w, may thicken) or Ice Density; empty: GEOtop's in fidelity. For sensitivity runs.")
	@In
	public String porosityCap = "";

	@Description("Stability correction of the turbulent fluxes over snow (GEOtop MoninObukhov; Both, Unstable only, Stable only, Neutral); empty: the configuration's.")
	@In
	public String stabilityCorrection = "";

	@Description("Capacity of snow cells above the soil (COL-3); not positive: 10 in fidelity, 11 in recommended.")
	@In
	@Unit("-")
	public int maxSnowCells = -1;

	@Description("Smoothing α of the snow equation of state (STA-1).")
	@In
	@Unit("K-1")
	public double alphaSnow = 1e5;

	@Description("Height of the wind measurement (GEOtop MeteoStationWindVelocitySensorHeight).")
	@In
	@Unit("m")
	public double windHeight = 2.0;

	@Description("Height of the air temperature measurement (GEOtop MeteoStationTemperatureSensorHeight).")
	@In
	@Unit("m")
	public double temperatureHeight = 2.0;

	@Description("Albedo of the soil under thin snow, visible and near infrared (GEOtop SoilAlbVisDry).")
	@In
	@Unit("-")
	public double groundAlbedo = 0.2;
	@Description("Albedo of the soil under thin snow, near infrared (GEOtop SoilAlbNIRDry); NaN: groundAlbedo.")
	@In
	@Unit("-")
	public double groundAlbedoNearInfrared = Double.NaN;
	@Description("Fidelity runs: GEOtop snow keywords replacing the defaults, Keyword=value separated by commas (GeotopSnowParameters). It also brings GEOtop's layering, compaction and percolation: to change only the parameters of the snow surface, use snowFreshAlbedoVis and the options after it.")
	@In
	public String geotopSnowParameters = "";

	/*
	 * SNOW SURFACE OF THE SITE: each option replaces the configuration's value and nothing else.
	 * Precedence: these options, then geotopSnowParameters, then the case's snow_surface, then the configuration.
	 */
	@Description("Albedo of fresh snow in the visible (GEOtop FreshSnowReflVis); NaN: the configuration's, 0.9.")
	@In
	@Unit("-")
	@Range(min = 0.0, max = 1.0)
	public double snowFreshAlbedoVis = Double.NaN;

	@Description("Albedo of fresh snow in the near infrared (GEOtop FreshSnowReflNIR); NaN: the configuration's, 0.65.")
	@In
	@Unit("-")
	@Range(min = 0.0, max = 1.0)
	public double snowFreshAlbedoNir = Double.NaN;

	@Description("Aerodynamic roughness length of snow (GEOtop SnowRoughness, given there in mm); NaN: the configuration's, 1e-4 m.")
	@In
	@Unit("m")
	public double snowRoughness = Double.NaN;

	@Description("Longwave emissivity of snow (GEOtop SnowEmissiv); NaN: the configuration's, 0.98.")
	@In
	@Unit("-")
	@Range(min = 0.0, max = 1.0)
	public double snowEmissivity = Double.NaN;

	@Description("Snowfall that restores the fresh-snow albedo (GEOtop MinPrecToRestoreFreshSnowAlbedo); NaN: the configuration's, 10 mm.")
	@In
	@Unit("mm")
	public double snowfallToRestoreAlbedo = Double.NaN;

	@Description("Absolute tolerance of the heat Newton.")
	@In
	@Unit("J m-2")
	public double heatTolerance = 1e-3;

	@Description("Iteration cap of the heat Newton.")
	@In
	@Unit("-")
	public int heatMaxIterations = 50;

	@Description("Picard iterations of the heat step.")
	@In
	@Unit("-")
	public int heatPicardIterations = 1;

	@Description("Water in the soil: Richards, or Fixed (heat only, GEOtop WaterBalance = 0).")
	@In
	public String soilWaterMode = "Richards";

	/*
	 * SITE
	 */
	@Description("Latitude of the column (GEOtop Latitude).")
	@In
	@Unit("deg")
	public double latitude;

	@Description("Longitude of the column, east positive (GEOtop Longitude).")
	@In
	@Unit("deg")
	public double longitude;

	@Description("Offset of the local standard time from UTC, for the solar geometry (GEOtop StandardTimeSimulation).")
	@In
	@Unit("h")
	public double standardTime = 0.0;

	@Description("Elevation of the column, for the pressure where it is missing (GEOtop PointElevation).")
	@In
	@Unit("m")
	public double elevation = 0.0;

	@Description("Slope of the column: the precipitation inputs, per unit horizontal area, are counted per unit area of the slope (P cos slope, GEOtop with ActualOrProjectedArea = 1), and the overburden of the compaction is reduced by cos slope; 0: the configuration's (flat).")
	@In
	@Unit("deg")
	public double slope = 0.0;

	@Description("Sky view factor V of the column, in (0, 1]: the estimated diffuse shortwave and sky longwave are V times the open-sky ones, the surface emits to the sky V of its longwave, and (1 - V) of the shortwave it reflected in the previous step comes back from the terrain as diffuse, as GEOtop with Surroundings = 0.")
	@In
	@Unit("-")
	public double skyViewFactor = 1.0;

	@Description("Clear-sky emissivity of the longwave estimate (GEOtop LWinParameterization).")
	@In
	public String clearSkyEmissivity = "Dilley OBrien 1998";

	@Description("Cloud transmissivity used before the first daylight step, where no average exists yet.")
	@In
	@Unit("-")
	public double defaultCloudTransmissivity = 1.0;

	@Description("Split of total precipitation: Geotop Linear or Kavetski.")
	@In
	public String precipitationPartition = "Geotop Linear";

	@Description("Temperature above which precipitation is all rain (Geotop Linear).")
	@In
	@Unit("°C")
	public double rainThreshold = 3.0;

	@Description("Temperature below which precipitation is all snow (Geotop Linear).")
	@In
	@Unit("°C")
	public double snowThreshold = -1.0;

	@Description("Kavetski partition: temperature of half rain, half snow, above the melting point.")
	@In
	@Unit("°C")
	public double kavetskiMeltingTemperature = 0.0;
	@Description("Kavetski partition: smoothing of the transition from snow to rain [K].")
	@In
	@Unit("K")
	public double kavetskiSmoothing = 1.0;

	/*
	 * CASE: the static inputs of a column from the case GeoPackage
	 */
	@Description("Case GeoPackage (CaseGeoPackage): with caseColumn, the station ID, latitude, longitude, elevation, sensor heights, slope, sky view factor and soil grid of that column, in place of the parameters; empty: the parameters.")
	@In
	public String caseFile = "";
	@Description("Column of the case GeoPackage (columns.id).")
	@In
	@Unit("-")
	public int caseColumn = 0;
	@Description("Named grid of the case (grids.grid_id, written by tools/casegrid) for the soil of the column; 0: the cells of soil_layers.")
	@In
	@Unit("-")
	public int caseGrid = 0;
	@Description("Initial condition of the case (ic_id): the soil profile and, if the case has it, the initial snow; 0: the column's.")
	@In
	@Unit("-")
	public int caseInitialCondition = 0;

	/** Forcing set of the case column, null when the case has one (see {@link CaseGeoPackage}). */
	private String caseForcing;
	/** Snow at the start, from the case; empty without. */
	private InitialSnowpack.Description initialSnow = new InitialSnowpack.Description(List.of(), 0.0);

	/*
	 * SOIL GRID: either a file, or the arrays of WHETGEO-1D's grid readers
	 */
	@Description("GeoPackage, NetCDF grid or folder of CSV inputs of WHETGEO-1D; empty: use the arrays below.")
	@In
	public String soilGridFile = "";

	@Description("Vertical coordinate of the cell centroids, zero at the soil surface, negative in the soil (when soilGridFile is empty).")
	@In
	@Unit("m")
	public double[] eta;
	@Description("z coordinate of the cell centroids, from the bottom of the column (when soilGridFile is empty).")
	@In
	@Unit("m")
	public double[] z;
	@Description("Distance between the centroids, for the gradients (when soilGridFile is empty).")
	@In
	@Unit("m")
	public double[] spaceDeltaZ;
	@Description("Thickness of the cells (when soilGridFile is empty).")
	@In
	@Unit("m")
	public double[] controlVolume;
	@Description("Initial water suction of the cells (when soilGridFile is empty).")
	@In
	@Unit("m")
	public double[] psiIC;
	@Description("Initial temperature of the cells (when soilGridFile is empty).")
	@In
	@Unit("K")
	public double[] temperature;
	@Description("Equation-state id of each cell (when soilGridFile is empty).")
	@In
	@Unit("-")
	public int[] inEquationStateID;
	@Description("Parameter-set id of each cell (when soilGridFile is empty).")
	@In
	@Unit("-")
	public int[] inParameterID;
	@Description("Hydraulic conductivity at saturation, per parameter set [m s-1].")
	@In
	@Unit("m s-1")
	public double[] ks;
	@Description("Saturated water content, per parameter set [-].")
	@In
	@Unit("-")
	public double[] thetaS;
	@Description("Residual water content, per parameter set [-].")
	@In
	@Unit("-")
	public double[] thetaR;
	@Description("First parameter of the retention curve, per parameter set (van Genuchten n).")
	@In
	@Unit("-")
	public double[] par1SWRC;
	@Description("Second parameter of the retention curve, per parameter set (van Genuchten alpha [m-1]).")
	@In
	@Unit("m-1")
	public double[] par2SWRC;
	@Description("Third parameter of the retention curve, per parameter set; unit of the closure equation.")
	@In
	public double[] par3SWRC;
	@Description("Fourth parameter of the retention curve, per parameter set; unit of the closure equation.")
	@In
	public double[] par4SWRC;
	@Description("Fifth parameter of the retention curve, per parameter set; unit of the closure equation.")
	@In
	public double[] par5SWRC;
	@Description("Compressibility of the soil matrix, per parameter set [Pa-1].")
	@In
	@Unit("Pa-1")
	public double[] alphaSpecificStorage;
	@Description("Compressibility of water, per parameter set [Pa-1].")
	@In
	@Unit("Pa-1")
	public double[] betaSpecificStorage;
	@Description("Density of the soil particles, per parameter set [kg m-3].")
	@In
	@Unit("kg m-3")
	public double[] soilParticlesDensity;
	@Description("Specific heat capacity of the soil particles, per parameter set [J kg-1 K-1].")
	@In
	@Unit("J kg-1 K-1")
	public double[] specificThermalCapacitySoilParticles;
	@Description("Thermal conductivity of the soil particles, per parameter set [W m-1 K-1].")
	@In
	@Unit("W m-1 K-1")
	public double[] thermalConductivitySoilParticles;
	@Description("Melting temperature of the soil water, per parameter set [K].")
	@In
	@Unit("K")
	public double[] meltingTemperature;

	@Description("Thermal conductivity of water; GEOtop 0.567, WHETGEO-1D 0.6.")
	@In
	@Unit("W m-1 K-1")
	public double thermalConductivityWater = 0.6;

	@Description("Coefficient for water suction dependence on temperature")
	@In
	@Unit("K")
	public double beta0 = -766.45;

	@Description("Reference temperature for soil water content")
	@In
	@Unit("K")
	public double referenceTemperatureSWRC = 278.15;

	@Description("Heat closures of the soil, per equation-state id: the freezing curve.")
	@In
	public String[] typeClosureEquation = { "Van Genuchten Dall Amico" };
	@Description("Heat closures of the soil, per equation-state id: the equation of state of the internal energy.")
	@In
	public String[] typeEquationState = { "FreezingSoilInternalEnergy" };
	@Description("Heat closures of the soil, per equation-state id: the thermal conductivity model.")
	@In
	public String[] typeThermalConductivity = { "Cosenza" };
	@Description("Thermal conductivity at the faces between cells (WHETGEO-1D models).")
	@In
	public String interfaceThermalConductivityModel = "Weighted Harmonic Mean";

	@Description("Water closures of the soil, per equation-state id: the retention curve.")
	@In
	public String[] typeWaterClosureEquation = { "Van Genuchten" };
	@Description("Water closures of the soil, per equation-state id: the equation of state of the water content.")
	@In
	public String[] typeWaterEquationState = { "Van Genuchten" };
	@Description("Water closures of the soil, per equation-state id: the unsaturated hydraulic conductivity model.")
	@In
	public String[] typeUHCModel = { "Mualem Van Genuchten" };
	@Description("Temperature correction of the hydraulic conductivity (WHETGEO-1D models; notemperature: none).")
	@In
	public String typeUHCTemperatureModel = "notemperature";
	@Description("Conductivity of the faces of Richards: WHETGEO's (max, min, arithmetic mean, ...) or GEOtop (upwind cell capped by the saturated conductivities with ice, viscosity correction); empty: GEOtop in fidelity, max in recommended.")
	@In
	public String interfaceHydraulicConductivityModel = "";
	@Description("Tolerance of the Nested Newton of Richards [m].")
	@In
	@Unit("m")
	public double waterNewtonTolerance = 1e-11;
	@Description("Maximum iterations of the Nested Newton of Richards.")
	@In
	@Unit("-")
	public int waterMaxIterations = 50;
	@Description("Longest substep of Richards inside a step.")
	@In
	@Unit("s")
	public double waterMaxSubstep = 1800.0;
	@Description("Ω of the impedance of ice on the hydraulic conductivity (GEOtop 7).")
	@In
	@Unit("-")
	public double iceImpedance = IceAwareRetention.GEOTOP_IMPEDANCE;

	/*
	 * BOUNDARY CONDITIONS (COL-6)
	 */
	@Description("Heat at the top of the bare soil: Dirichlet, Neumann or Bulk Transfer.")
	@In
	public String bareSoilTopType = "Bulk Transfer";
	@Description("Constant value of the bare-soil top: temperature [°C] or flux [W m-2].")
	@In
	@Unit("°C or W m-2")
	public double bareSoilTopValue = Double.NaN;
	@Description("Transfer coefficient of the Bulk Transfer top.")
	@In
	@Unit("W m-2 K-1")
	public double bareSoilTransfer = 10.0;
	@Description("Energy Balance top: roughness length of the bare soil (GEOtop SoilRoughness, default 10 mm).")
	@In
	@Unit("m")
	public double soilRoughness = 0.01;
	@Description("Energy Balance top: emissivity of the bare soil (GEOtop SoilEmissiv).")
	@In
	@Unit("-")
	public double soilEmissivity = 0.96;
	@Description("Energy Balance top: visible albedo of the saturated soil (GEOtop SoilAlbVisWet); NaN: the dry one (groundAlbedo).")
	@In
	@Unit("-")
	public double groundAlbedoWet = Double.NaN;
	@Description("Energy Balance top: near-infrared albedo of the saturated soil (GEOtop SoilAlbNIRWet); NaN: the dry one (groundAlbedoNearInfrared).")
	@In
	@Unit("-")
	public double groundAlbedoNearInfraredWet = Double.NaN;
	@Description("Series of the bare-soil top value (temperature [°C] or flux [W m-2]) by stationID, in place of the constant bareSoilTopValue.")
	@In
	@Unit("°C or W m-2")
	public Map<Integer, double[]> inTopBC;

	@Description("Heat at the top of the snow: Surface Energy Balance (default), Dirichlet or Neumann.")
	@In
	public String snowTopType = "Surface Energy Balance";
	@Description("Constant value of the snow top: temperature [°C, capped at 0] or flux into the snow [W m-2].")
	@In
	@Unit("°C or W m-2")
	public double snowTopValue = Double.NaN;
	@Description("Series of the snow-top value by stationID, in place of the constant snowTopValue.")
	@In
	@Unit("°C or W m-2")
	public Map<Integer, double[]> inSnowTopBC;

	@Description("Heat at the bottom: Bottom Dirichlet, Bottom Neumann, Bottom No Gradient.")
	@In
	public String bottomBCType = "Bottom No Gradient";
	@Description("Constant value at the bottom: temperature [°C] or flux into the column [W m-2].")
	@In
	@Unit("°C or W m-2")
	public double bottomBCValue = 0.0;
	@Description("Series of the bottom heat value by stationID, in place of the constant bottomBCValue.")
	@In
	@Unit("°C or W m-2")
	public Map<Integer, double[]> inBottomBC;

	@Description("Bottom of Richards: any of WHETGEO-1D's (Bottom Free Drainage, Bottom Impervious, Bottom Dirichlet, ...).")
	@In
	public String soilWaterBottomType = "Bottom Free Drainage";
	@Description("Constant value at the bottom of Richards: suction [m] (Dirichlet) or flux, as the bottom type requires.")
	@In
	@Unit("m or m s-1")
	public double soilWaterBottomValue = 0.0;
	@Description("Series of the bottom value of Richards by stationID, in place of the constant soilWaterBottomValue.")
	@In
	@Unit("m or m s-1")
	public Map<Integer, double[]> inSoilWaterBottomBC;

	/*
	 * FORCING
	 */
	@Description("The station ID in the timeseries files")
	@In
	@Unit("-")
	public int stationID;
	@Description("End of the step, yyyy-MM-dd HH:mm UTC, as the OMS readers give it")
	@In
	public String inCurrentDate;
	@Description("Step length")
	@In
	@Unit("s")
	public double tTimeStep = 3600.0;

	@Description("Air temperature by stationID.")
	@In
	@Unit("°C")
	public Map<Integer, double[]> inAirTemperature;
	@Description("Relative humidity of the air by stationID.")
	@In
	@Unit("%")
	public Map<Integer, double[]> inRelativeHumidity;
	@Description("Wind speed by stationID, at windHeight.")
	@In
	@Unit("m s-1")
	public Map<Integer, double[]> inWindSpeed;
	@Description("Air pressure by stationID; missing: from the elevation.")
	@In
	@Unit("Pa")
	public Map<Integer, double[]> inPressure;
	@Description("Global shortwave on the horizontal by stationID, split into beam and diffuse when those are missing.")
	@In
	@Unit("W m-2")
	public Map<Integer, double[]> inShortwaveGlobal;
	@Description("Beam shortwave by stationID (on the horizontal, or on the slope from TerrainShortwaveMain).")
	@In
	@Unit("W m-2")
	public Map<Integer, double[]> inShortwaveDirect;
	@Description("Diffuse shortwave by stationID (on the horizontal, or on the slope from TerrainShortwaveMain).")
	@In
	@Unit("W m-2")
	public Map<Integer, double[]> inShortwaveDiffuse;
	@Description("Incoming longwave by stationID; missing: estimated from air temperature, humidity and cloud transmissivity.")
	@In
	@Unit("W m-2")
	public Map<Integer, double[]> inLongwaveIn;
	@Description("Cloud transmissivity by stationID: with no shortwave measured it scales the clear-sky shortwave; it also enters the incoming longwave. Missing: from the measured shortwave.")
	@In
	@Unit("-")
	public Map<Integer, double[]> inCloudTransmissivity;
	@Description("Total precipitation in the step by stationID, split into rain and snow by the partition.")
	@In
	@Unit("mm")
	public Map<Integer, double[]> inPrecipitation;
	@Description("Rainfall in the step by stationID, already split (with inSnowfall, in place of inPrecipitation).")
	@In
	@Unit("mm")
	public Map<Integer, double[]> inRainfall;
	@Description("Snowfall in the step by stationID, as water equivalent, already split.")
	@In
	@Unit("mm")
	public Map<Integer, double[]> inSnowfall;
	@Description("Temperature of the precipitation by stationID; where given it replaces the wet-bulb temperature of the configuration's rule, within the same limits at 0 °C.")
	@In
	@Unit("°C")
	public Map<Integer, double[]> inPrecipitationTemperature;
	@Description("Cosine of the incidence of the beam on the surface, for the snow albedo; missing: sine of the solar height (flat).")
	@In
	@Unit("-")
	public Map<Integer, double[]> inCosIncidence;
	@Description("Evaporation from the top soil cell in the step, applied only without snow (LINK-2), e.g. GEOtop's Evap_surface in a fidelity run.")
	@In
	@Unit("mm")
	public Map<Integer, double[]> inEvaporation;

	/*
	 * RUN HEADER AND OUTPUT
	 */
	@Description("Version of the code for the run header; empty: the package version.")
	@In
	public String codeVersion = "";
	@Description("Input files to hash in the run header, separated by commas (the soil grid file is added).")
	@In
	public String inputFiles = "";
	@Description("Where the output writers write (folder or file prefix).")
	@In
	public String outputPath = "";
	@Description("Period of the output records [s], aggregated as GEOtop's DtPlotPoint; 0: every step.")
	@In
	@Unit("s")
	public double outputInterval = 0.0;
	@Description("Offset from UTC of the dates in the CSV outputs, e.g. GEOtop's local standard time; the NetCDF time stays UTC.")
	@In
	@Unit("h")
	public double outputStandardTime = 0.0;
	@Description("Writers to use instead of the default ones of createWriters(), e.g. in tests.")
	@In
	public List<SnowSoilOutputWriter> writers;

	/*
	 * STEP CONTROL AND RESTART (SOL-5, ARCH-5)
	 */
	@Description("Skin node of the surface balance, over snow and bare soil (SURF-1/2): None, Geotop (re-solved without the skin above 0 degC over snow) or Capped (held at 0 degC over snow); empty: Geotop in fidelity, Capped in recommended.")
	@In
	public String skinNode = "";

	@Description("Shortwave absorbed below the snow surface (SNOW-7): None, Geotop (extinction of each cell on the cumulative depth), Compounded (all the net shortwave, compounded cell by cell) or Visible (the near infrared at the surface, the visible compounded cell by cell); empty: Geotop in fidelity, Visible in recommended.")
	@In
	public String shortwavePenetration = "";

	@Description("Halvings of a step that does not converge before giving up (SOL-5).")
	@In
	@Unit("-")
	public int maxHalvings = 4;
	@Description("When the finest sub-step still fails: Stop (the default) or Flag (accept it, marked degraded).")
	@In
	public String onNonConvergence = "Stop";
	@Description("Folder of the restart states; empty: none.")
	@In
	public String restartPath = "";
	@Description("Period of the restart states [s]; 0: none.")
	@In
	@Unit("s")
	public double restartInterval = 0.0;
	@Description("Extra acceptance criteria of the steps, e.g. of a validation run or a fault injected by a test.")
	@In
	public List<StepController.Check> stepChecks;
	@Description("Restart state to carry on from; empty: start from the initial conditions.")
	@In
	public String resumeFrom = "";

	@Description("Snow water equivalent at the end of the step.")
	@Out
	@Unit("kg m-2")
	public double outSnowWaterEquivalent;
	@Description("Snow depth at the end of the step.")
	@Out
	@Unit("m")
	public double outSnowDepth;
	@Description("Number of snow cells at the end of the step.")
	@Out
	@Unit("-")
	public int outSnowCells;
	@Description("Surface (skin) temperature of the step.")
	@Out
	@Unit("K")
	public double outSurfaceTemperature;
	@Description("Temperature of the soil cells at the end of the step.")
	@Out
	@Unit("K")
	public double[] outSoilTemperature;
	@Description("Water suction of the soil cells at the end of the step.")
	@Out
	@Unit("m")
	public double[] outSoilSuction;
	@Description("Ice content of the soil cells at the end of the step.")
	@Out
	@Unit("-")
	public double[] outSoilIce;
	@Description("Water entering the soil at its surface in the step (rain and melt).")
	@Out
	@Unit("kg m-2")
	public double outSoilInput;
	@Description("Rainfall used in the step, after the partition.")
	@Out
	@Unit("kg m-2")
	public double outRainfall;
	@Description("Snowfall used in the step, after the partition, as water equivalent.")
	@Out
	@Unit("kg m-2")
	public double outSnowfall;
	@Description("Air pressure used in the step, measured or from the elevation.")
	@Out
	@Unit("Pa")
	public double outPressure;
	@Description("Incoming longwave used in the step, measured or estimated.")
	@Out
	@Unit("W m-2")
	public double outLongwaveIn;
	@Description("Cloud transmissivity used in the step.")
	@Out
	@Unit("-")
	public double outCloudTransmissivity;
	@Out
	@Description("Shortwave on the horizontal used in the step, beam plus diffuse, measured or estimated.")
	@Unit("W m-2")
	public double outShortwaveGlobal;
	@Description("Full result of the step (snow cells, budgets, diagnostics), for the writers.")
	@Out
	public SnowSoilStepResult outStepResult;
	@Description("Bare-soil surface fluxes of the step at its final top temperature, with the Energy Balance top and no snow; null otherwise.")
	@Out
	public SurfaceFluxes outBareSoilFluxes;
	@Description("Net radiation of the bare soil in the step, SWnet + LWnet [W m-2], keyed by stationID as the GEOframe series, for GEOET's soil evaporation (through a feedback: the value of the previous step); -9999 with snow on the ground or without the Energy Balance top.")
	@Out
	@Unit("W m-2")
	public HashMap<Integer, double[]> outBareSoilNetRadiation;
	@Description("Heat flux into the soil at its surface in the step [W m-2, positive downwards], keyed by stationID, for GEOET (the G of Penman-Monteith); -9999 with snow on the ground.")
	@Out
	@Unit("W m-2")
	public HashMap<Integer, double[]> outSoilHeatFlux;
	@Description("Header of the run (configuration, grid, station), for the writers.")
	@Out
	public RunHeader outRunHeader;
	@Description("Diagnostics of the run so far (balances, iterations, step rejections), for the writers.")
	@Out
	public RunDiagnostics outRunDiagnostics;

	private SnowSoilSolver solver;
	private StepController controller;
	private OutputOptions outputOptions;
	private List<SnowSoilOutputWriter> activeWriters;
	private SolarGeometry site;
	private CloudTransmissivity clouds;
	private DailyCloudiness.Running cloudiness;
	private IncomingLongwave.ClearSkyEmissivity emissivity;
	private PrecipitationPartition partition;
	/** The snow surface of the case's point (snow_surface), NONE without a case or a row. */
	private SnowSurfaceParameters caseSnowSurface = SnowSurfaceParameters.NONE;
	private BareSoilTop bareSoilTop;
	private BareSoilEnergyBalance bareSoilBalance;
	private BareSoilEnergyBalance.Step bareSoilStep;
	private double bareSoilStartTemperature;
	private SoilWaterContent topWaterContent;
	private double topThetaR;
	private double topThetaS;
	private SnowTop snowTop;
	private DiffusionBoundaryConditionType bottomType;
	private double[] soilDepth;
	private double[] soilThickness;
	/** Shortwave reflected by the surface in the last step [W m-2], GEOtop's {@code SWrefl_surr}. */
	private double reflectedShortwave;

	/** One step of the column. */
	@Execute
	public void solve() throws Exception {
		if (solver == null) {
			setup();
		}
		long end = epochSeconds(inCurrentDate);
		double[] forcingStateBefore = forcingState();
		StepForcing forcing = forcing(end);
		SnowSoilStepResult result;
		try {
			result = advance(forcing);
		} catch (StepNotConvergedException e) {
			throw stopOnFailure(e, forcingStateBefore);
		}
		publish(result);
		outRunDiagnostics = controller.diagnostics();
		SurfaceFluxes bareSoil = null;
		double skin = Double.NaN;
		SnowSoilSolver.SurfaceSolution surfaceSolution = solver.lastSurface();
		if (bareSoilStep != null && result.surface() == null && surfaceSolution != null
				&& !surfaceSolution.overSnow() && surfaceSolution.fluxes() != null) {
			// the skin (or the top cell) and the balance of the bare soil, as the solver coupled them
			skin = surfaceSolution.surfaceTemperature();
			bareSoil = surfaceSolution.fluxes();
		} else if (result.snow().isEmpty() && forcing.bareSoilTop() instanceof TopBoundary.SurfaceTemperature imposed) {
			// bare soil at an imposed surface temperature: that is the surface, not the top cell
			skin = imposed.temperature();
		}
		outBareSoilFluxes = bareSoil;
		reflectedShortwave = reflected(result, bareSoil);
		// the GEOframe series for GEOET: bare soil only, missing under snow (no soil evaporation there, LINK-2)
		boolean bare = result.snow().isEmpty() && result.surface() == null;
		outBareSoilNetRadiation = new HashMap<>(Map.of(stationID,
				new double[] { bareSoil == null ? NODATA : bareSoil.netShortwave() + bareSoil.netLongwave() }));
		outSoilHeatFlux = new HashMap<>(Map.of(stationID,
				new double[] { bare ? result.heat().surfaceFlux() : NODATA }));
		if (Double.isNaN(result.surfaceTemperature()) && !Double.isNaN(skin)) {
			outSurfaceTemperature = skin;
		}
		for (SnowSoilOutputWriter writer : activeWriters) {
			writer.bareSoilSurface(bareSoil, skin);
			writer.write(end, solver, result);
		}
	}

	/** Closes the writers at the end of the run. */
	@Finalize
	public void close() throws IOException {
		if (controller != null && activeWriters != null) {
			RunDiagnostics d = controller.diagnostics();
			System.out.println("snowsoil: " + d.intervals() + " steps, " + d.substeps() + " accepted solver steps, "
					+ d.rejections() + " rejected, " + d.degradedSteps() + " degraded");
			ColumnBalance worst = d.maxAbs();
			ColumnBalance total = d.total();
			System.out.printf(java.util.Locale.ROOT,
					"snowsoil: column balance (VAL-7), worst step %.3g kg m-2 and %.3g J m-2, run %.3g kg m-2 and"
							+ " %.3g J m-2 (of which explained %.3g kg m-2 and %.3g J m-2)%n",
					worst.massClosure(), worst.energyClosure(), total.massClosure(), total.energyClosure(),
					total.explainedMassClosure(), total.explainedEnergyClosure());
			StepController.VanishedPacks vanished = controller.vanishedPacks();
			System.out.printf(java.util.Locale.ROOT,
					"snowsoil: %d vanishing packs released to the soil (SOIL-4), %.3g kg m-2 and %.3g J m-2%n",
					vanished.events(), vanished.mass(), vanished.energy());
		}
		if (activeWriters == null) {
			return;
		}
		IOException failure = null;
		for (SnowSoilOutputWriter writer : activeWriters) {
			try {
				writer.close();
			} catch (IOException e) {
				failure = e;
			}
		}
		activeWriters = null;
		if (failure != null) {
			throw failure;
		}
	}

	/** The column, for writers and tests; null before the first step. */
	public SnowSoilSolver solver() {
		return solver;
	}

	/**
	 * Advances the column by one step through the {@link StepController}: a
	 * step that does not converge is rolled back and covered by halved
	 * sub-steps (SOL-5), and the restart states go out at their interval
	 * (ARCH-5). The solver is never stepped otherwise.
	 */
	private SnowSoilStepResult advance(StepForcing forcing) {
		StepController.ControlledStep step = controller.advance(forcing);
		// every rejection goes to the log of the run (SOL-5 item 5)
		for (org.geoframe.whetgeo1d.core.snowsoil.StepRejection rejection : step.rejections()) {
			System.out.println("snowsoil: " + rejection.describe());
		}
		return step.result();
	}

	/**
	 * Stop on a step that does not converge (SOL-5, policy {@code Stop}): the
	 * controller has left the solver at the start of the failed interval, the
	 * last accepted state. That state goes to {@link #restartPath} (or to
	 * {@link #outputPath} without one) as the usual pair
	 * {@code snowsoil_restart_<t>.bin} + {@code .forcing}, with the forcing
	 * state as it was before the failed step, and the rejections of the run to
	 * {@code snowsoil_rejections_<t>.txt}; the writers are closed, so that the
	 * outputs up to the last accepted step are complete; the failure is
	 * rethrown saying where the state is. A run resumed from it with
	 * {@link #resumeFrom} goes on as the continuous run would have.
	 *
	 * @param forcingState state of the forcing estimates before the failed step
	 */
	private StepNotConvergedException stopOnFailure(StepNotConvergedException e, double[] forcingState) {
		// the controller has already logged the rejections of the failed interval
		StringBuilder log = new StringBuilder();
		for (StepRejection r : controller.rejectionLog()) {
			log.append(r.describe()).append('\n');
		}
		String where = "not saved (no restartPath or outputPath)";
		String folderName = restartPath != null && !restartPath.isBlank() ? restartPath
				: outputPath != null && !outputPath.isBlank() ? outputPath : null;
		if (folderName != null) {
			try {
				Path folder = Files.createDirectories(Path.of(folderName));
				SnowSoilRestart state = controller.checkpoint();
				long t = (long) state.time();
				Path file = folder.resolve(String.format("snowsoil_restart_%d.bin", t));
				try (OutputStream out = Files.newOutputStream(file)) {
					state.write(out);
				}
				writeForcingState(forcingStateFile(file), forcingState);
				Files.writeString(folder.resolve(String.format("snowsoil_rejections_%d.txt", t)), log.toString());
				where = "saved in " + file + " (resume with resumeFrom)";
			} catch (IOException | RuntimeException io) {
				e.addSuppressed(io);
				where = "could not be saved: " + io.getMessage();
			}
		}
		System.err.println("SnowSoilSolver1DMain: rejected steps of the run:\n" + log);
		try {
			close();
		} catch (IOException io) {
			e.addSuppressed(io);
		}
		return new StepNotConvergedException(e.getMessage() + ". The run stopped at " + inCurrentDate
				+ "; the state of the last accepted step (" + (long) controller.time() + " s) " + where, e);
	}

	/**
	 * The writers of the run: those given in {@link #writers}, if any;
	 * otherwise, with an {@link #outputPath}, the NetCDF file
	 * {@code snowsoil.nc} and the GEOtop-like CSV files in that folder; none
	 * without it.
	 */
	protected List<SnowSoilOutputWriter> createWriters() {
		if (writers != null) {
			return new ArrayList<>(writers);
		}
		List<SnowSoilOutputWriter> result = new ArrayList<>();
		if (outputPath != null && !outputPath.isBlank()) {
			Path folder = Path.of(outputPath);
			result.add(new SnowSoilNetcdfWriter(folder.resolve("snowsoil.nc"), outputOptions));
			result.add(new SnowSoilCsvWriter(folder, outputOptions));
		}
		return result;
	}

	/* ---------------------------------------------------------------- setup */

	private void setup() throws Exception {
		Configuration config = EnumUtils.fromString(Configuration.class, configuration);
		boolean fidelity = config == Configuration.FIDELITY;
		SoilGridInputs grid;
		if (caseFile != null && !caseFile.isBlank()) {
			grid = takeCase();
		} else {
			grid = soilGridFile == null || soilGridFile.isBlank() ? null : SoilGridInputs.read(soilGridFile);
		}
		if (grid != null) {
			takeGrid(grid);
		}
		if (z == null || controlVolume == null || psiIC == null || temperature == null) {
			throw new IllegalArgumentException("no soil grid: give soilGridFile or the grid arrays");
		}
		int n = controlVolume.length;
		soilThickness = controlVolume.clone();
		soilDepth = new double[n];
		double top = z[n - 1] + 0.5 * controlVolume[n - 1];
		for (int i = 0; i < n; i++) {
			soilDepth[i] = eta != null ? -eta[i] : top - z[i];
		}

		int m = thetaS.length;
		Parameters parameters = new Parameters(1000.0, 920.0, 4188.0, 2117.0, thermalConductivityWater, 2.29,
				333700, 273.15, referenceTemperatureSWRC, beta0, thetaS, thetaR, soilParticlesDensity,
				specificThermalCapacitySoilParticles, thermalConductivitySoilParticles,
				orFill(meltingTemperature, m, 273.15), par1SWRC, par2SWRC, orFill(par3SWRC, m, NODATA),
				orFill(par4SWRC, m, NODATA), orFill(par5SWRC, m, NODATA), ks, orFill(alphaSpecificStorage, m, 0.0),
				orFill(betaSpecificStorage, m, 0.0));
		SoilHeatSetup soil = new SoilHeatSetup(z.clone(), spaceDeltaZ.clone(), controlVolume.clone(), psiIC.clone(),
				temperature.clone(), inEquationStateID.clone(), inParameterID.clone(), typeClosureEquation,
				typeEquationState, typeThermalConductivity, interfaceThermalConductivityModel, parameters);

		SoilWaterProperties water = null;
		if (EnumUtils.fromString(SoilWaterMode.class, soilWaterMode) == SoilWaterMode.RICHARDS) {
			water = new SoilWaterProperties(typeWaterClosureEquation, typeWaterEquationState, typeUHCModel,
					typeUHCTemperatureModel,
					interfaceHydraulicConductivityModel == null || interfaceHydraulicConductivityModel.isBlank()
							? (fidelity ? SoilWaterDriver.GEOTOP_INTERFACE : "max")
							: interfaceHydraulicConductivityModel,
					RichardsBoundaryConditionType.fromString(soilWaterBottomType), waterNewtonTolerance,
					waterMaxIterations, 1, waterMaxSubstep, iceImpedance);
		}

		SnowEquationOfState eos = new SnowEquationOfState(alphaSnow);
		SnowProcesses processes = fidelity ? SnowProcesses.geotop(eos, windHeight, temperatureHeight)
				: SnowProcesses.recommended(eos, windHeight, temperatureHeight);
		if (stabilityCorrection != null && !stabilityCorrection.isBlank()) {
			processes = withStability(processes, EnumUtils.fromString(StabilityCorrection.class, stabilityCorrection));
		}
		processes = caseSnowSurface.apply(processes);
		processes = GeotopSnowParameters.parse(geotopSnowParameters).apply(processes);
		processes = snowSurfaceOptions().apply(processes);
		if (thinSnowRegime != null && !thinSnowRegime.isBlank()) {
			processes = processes.withThinSnow(thinSnowRegime.trim().equalsIgnoreCase("none") ? ThinSnow.none()
					: processes.thinSnow().roughnessThreshold() > 0.0 ? processes.thinSnow() : ThinSnow.geotop());
		}
		if (porosityCap != null && !porosityCap.isBlank()
				&& processes.compaction() instanceof GeotopCompaction compaction) {
			GeotopCompaction.Parameters c = compaction.parameters();
			boolean geotopCap = porosityCap.trim().equalsIgnoreCase("geotop");
			processes = processes.withCompaction(new GeotopCompaction(new GeotopCompaction.Parameters(
					c.maxIceVolumeFraction(), c.dryDeformationRate(), c.densityCutoff(), c.wetDeformationRate(),
					c.viscosity(), c.minimumIceMass(), geotopCap), processes.equationOfState()));
		}
		if (slope != 0.0) {
			processes = processes.withSlopeAngle(Math.toRadians(slope));
		}
		if (skinNode != null && !skinNode.isBlank()) {
			processes = processes.withSkin(EnumUtils.fromString(SkinNode.class, skinNode.trim()));
		}
		if (shortwavePenetration != null && !shortwavePenetration.isBlank()) {
			processes = processes.withShortwavePenetration(
					EnumUtils.fromString(ShortwavePenetration.class, shortwavePenetration.trim()));
		}
		SnowThermalConductivity conductivity = snowThermalConductivity == null || snowThermalConductivity.isBlank()
				? (fidelity ? SnowThermalConductivity.COSENZA : SnowThermalConductivity.JORDAN_1991)
				: EnumUtils.fromString(SnowThermalConductivity.class, snowThermalConductivity);
		int capacity = maxSnowCells > 0 ? maxSnowCells : (fidelity ? 10 : 11);
		SnowHeatProperties.FaceConductance faces = faceConductance == null || faceConductance.isBlank()
				? (fidelity ? SnowHeatProperties.FaceConductance.GEOTOP_MEAN_OF_ARGUMENTS
						: SnowHeatProperties.FaceConductance.HARMONIC_MEAN)
				: EnumUtils.fromString(SnowHeatProperties.FaceConductance.class, faceConductance);
		SnowHeatProperties heat = new SnowHeatProperties(eos, conductivity, capacity, faces);
		bottomType = DiffusionBoundaryConditionType.fromString(bottomBCType);
		if (bottomType.name().startsWith("TOP")) {
			throw new IllegalArgumentException("bottomBCType must be a bottom condition, got " + bottomBCType);
		}
		NewtonSettings newton = new NewtonSettings(heatTolerance, NewtonSettings.defaults().roundOffSafety(),
				heatMaxIterations, heatPicardIterations);
		InitialSnowpack.Snowpack pack = InitialSnowpack.cells(initialSnow, eos, processes.restratification(),
				Math.min(capacity, restratificationCells(processes)));
		solver = new SnowSoilSolver(soil, water, heat, bottomType, newton, processes, pack.cells(), pack.surfaceAge());

		site = SolarGeometry.ofDegrees(latitude, longitude, standardTime);
		clouds = CloudTransmissivity.flat(site);
		cloudiness = new DailyCloudiness.Running();
		emissivity = EnumUtils.fromString(IncomingLongwave.ClearSkyEmissivity.class, clearSkyEmissivity);
		partition = EnumUtils.fromString(Partition.class, precipitationPartition) == Partition.KAVETSKI
				? new PrecipitationPartition.Kavetski(kavetskiMeltingTemperature + MELTING_TEMPERATURE,
						kavetskiSmoothing)
				: new PrecipitationPartition.GeotopLinear(rainThreshold + MELTING_TEMPERATURE,
						snowThreshold + MELTING_TEMPERATURE);
		bareSoilTop = EnumUtils.fromString(BareSoilTop.class, bareSoilTopType);
		if (bareSoilTop == BareSoilTop.ENERGY_BALANCE) {
			double nir = Double.isNaN(groundAlbedoNearInfrared) ? groundAlbedo : groundAlbedoNearInfrared;
			bareSoilBalance = new BareSoilEnergyBalance(
					BareSoilEnergyBalance.soilTurbulence(processes.turbulence().parameters(), soilRoughness),
					soilEmissivity, groundAlbedo, Double.isNaN(groundAlbedoWet) ? groundAlbedo : groundAlbedoWet, nir,
					Double.isNaN(groundAlbedoNearInfraredWet) ? nir : groundAlbedoNearInfraredWet);
			int topCell = n - 1;
			int id = inParameterID[topCell];
			topThetaR = thetaR[id];
			topThetaS = thetaS[id];
			topWaterContent = water == null ? null : SoilWaterContent.vanGenuchten(soil);
		}
		snowTop = EnumUtils.fromString(SnowTop.class, snowTopType);

		Map<String, String> attributes = new LinkedHashMap<>();
		attributes.put("snowThermalConductivity", conductivity.name());
		attributes.put("faceConductance", faces.name());
		attributes.put("stabilityCorrection", processes.turbulence().parameters().stability().name());
		attributes.put("maxSnowCells", Integer.toString(capacity));
		attributes.put("alphaSnow", Double.toString(alphaSnow));
		attributes.put("skinNode", processes.skin().name());
		attributes.put("shortwavePenetration", processes.shortwavePenetration().name());
		if (geotopSnowParameters != null && !geotopSnowParameters.isBlank()) {
			attributes.put("geotopSnowParameters", geotopSnowParameters.trim());
		}
		SnowSurfaceParameters surface = snowSurfaceOptions().orElse(caseSnowSurface);
		if (!surface.isEmpty()) {
			attributes.put("snowSurface", surface.toString());
		}
		attributes.put("windHeight", Double.toString(windHeight));
		attributes.put("temperatureHeight", Double.toString(temperatureHeight));
		attributes.put("soilWaterMode", EnumUtils.fromString(SoilWaterMode.class, soilWaterMode).name());
		attributes.put("bareSoilTop", bareSoilTop.name());
		if (bareSoilBalance != null) {
			attributes.put("soilRoughness", Double.toString(soilRoughness));
			attributes.put("soilEmissivity", Double.toString(soilEmissivity));
		}
		attributes.put("snowTop", snowTop.name());
		attributes.put("bottomBC", bottomType.name());
		attributes.put("soilWaterBottomBC", water == null ? "none" : water.bottomType().name());
		if (water != null) {
			attributes.put("interfaceHydraulicConductivity", water.interfaceHydraulicConductivityModel());
		}
		attributes.put("latitude", Double.toString(latitude));
		attributes.put("longitude", Double.toString(longitude));
		attributes.put("standardTime", Double.toString(standardTime));
		attributes.put("elevation", Double.toString(elevation));
		if (caseFile != null && !caseFile.isBlank()) {
			attributes.put("caseColumn", Integer.toString(caseColumn));
			if (caseGrid != 0) {
				attributes.put("caseGrid", Integer.toString(caseGrid));
			}
			if (caseInitialCondition != 0) {
				attributes.put("caseInitialCondition", Integer.toString(caseInitialCondition));
			}
			if (!initialSnow.layers().isEmpty()) {
				attributes.put("initialSnow", String.format(java.util.Locale.ROOT,
						"%d layers, %.6g kg m-2, %.6g J m-2, age %.6g d", initialSnow.layers().size(),
						initialSnow.mass(), initialSnow.internalEnergy(), initialSnow.ageDays()));
			}
			if (caseForcing != null) {
				attributes.put("caseForcing", caseForcing);
			}
		}
		// terrain only when there is one: flat runs keep their header and restart label
		if (slope != 0.0) {
			attributes.put("slope", Double.toString(slope));
		}
		if (skyViewFactor != 1.0) {
			attributes.put("skyViewFactor", Double.toString(skyViewFactor));
		}
		attributes.put("clearSkyEmissivity", emissivity.name());
		attributes.put("precipitationPartition", partition.toString());
		attributes.put("timeStep", Double.toString(tTimeStep));
		for (String file : inputFileList()) {
			attributes.put("sha256:" + Path.of(file).getFileName(), sha256(Path.of(file)));
		}
		outRunHeader = new RunHeader(version(), config.name().toLowerCase(), attributes, soilDepth, soilThickness);
		startController(attributes);

		outputOptions = OutputOptions.of(eos, capacity).everySeconds(Math.round(outputInterval))
				.inZone(ZoneOffset.ofTotalSeconds((int) Math.round(outputStandardTime * 3600.0)));
		if (isVanGenuchten(typeClosureEquation) && isVanGenuchten(typeWaterClosureEquation)) {
			outputOptions = outputOptions.withSoilWaterContent(SoilWaterContent.vanGenuchten(soil));
		}
		activeWriters = createWriters();
		for (SnowSoilOutputWriter writer : activeWriters) {
			writer.open(outRunHeader);
		}
	}

	/**
	 * The step controller, new or carried on from {@link #resumeFrom}. Its
	 * label is the hash of the configuration entries without the input hashes,
	 * so that a run resumes only with the configuration that wrote the state,
	 * while the forcing files may grow.
	 */
	private void startController(Map<String, String> attributes) throws IOException {
		StepControlSettings settings = StepControlSettings.defaults().withMaxHalvings(maxHalvings)
				.withOnFailure(EnumUtils.fromString(FailurePolicy.class, onNonConvergence))
				.withRestartInterval(restartInterval);
		StringBuilder entries = new StringBuilder("configuration=" + outRunHeader.configuration() + "\n");
		attributes.forEach((key, value) -> {
			if (!key.startsWith("sha256:")) {
				entries.append(key).append('=').append(value).append('\n');
			}
		});
		String label = sha256(entries.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
		if (resumeFrom != null && !resumeFrom.isBlank()) {
			try (InputStream in = Files.newInputStream(Path.of(resumeFrom))) {
				controller = StepController.resume(solver, settings, SnowSoilRestart.read(in), label);
			}
			double[] state = readForcingState(forcingStateFile(Path.of(resumeFrom)));
			cloudiness = DailyCloudiness.Running.of(java.util.Arrays.copyOf(state, state.length - 1));
			reflectedShortwave = state[state.length - 1];
		} else {
			controller = new StepController(solver, settings, epochSeconds(inCurrentDate) - tTimeStep, label);
		}
		if (stepChecks != null) {
			stepChecks.forEach(controller::addCheck);
		}
		if (restartPath != null && !restartPath.isBlank() && restartInterval > 0.0) {
			Path folder = Files.createDirectories(Path.of(restartPath));
			controller.onRestart(state -> {
				Path file = folder.resolve(String.format("snowsoil_restart_%d.bin", (long) state.time()));
				try (OutputStream out = Files.newOutputStream(file)) {
					state.write(out);
					writeForcingState(forcingStateFile(file));
				} catch (IOException e) {
					throw new UncheckedIOException("cannot write the restart state " + file, e);
				}
			});
		}
	}

	/**
	 * The state of the forcing estimates kept by the component, which a resumed
	 * run needs to go on bitwise (the running daily cloud transmissivity of
	 * the longwave estimate, then the shortwave reflected in the last step),
	 * in a file beside the solver's restart state: {@code <name>.forcing}.
	 * Format: magic, version 2, number of doubles, raw doubles. Version 1 had no
	 * reflected shortwave: it reads as 0.
	 */
	private static Path forcingStateFile(Path restart) {
		String name = restart.getFileName().toString();
		int dot = name.lastIndexOf('.');
		return restart.resolveSibling((dot > 0 ? name.substring(0, dot) : name) + ".forcing");
	}

	private static final int FORCING_STATE_MAGIC = 0x534E4643; // "SNFC"

	private void writeForcingState(Path file) throws IOException {
		writeForcingState(file, forcingState());
	}

	private double[] forcingState() {
		double[] cloud = cloudiness.state();
		double[] state = java.util.Arrays.copyOf(cloud, cloud.length + 1);
		state[cloud.length] = reflectedShortwave;
		return state;
	}

	private static void writeForcingState(Path file, double[] state) throws IOException {
		try (var out = new java.io.DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(file)))) {
			out.writeInt(FORCING_STATE_MAGIC);
			out.writeInt(2);
			out.writeInt(state.length);
			for (double v : state) {
				out.writeLong(Double.doubleToRawLongBits(v));
			}
		}
	}

	private static double[] readForcingState(Path file) throws IOException {
		if (!Files.exists(file)) {
			throw new IOException("missing the forcing state " + file + " beside the restart state");
		}
		try (var in = new java.io.DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file)))) {
			int version = in.readInt() == FORCING_STATE_MAGIC ? in.readInt() : -1;
			if (version != 1 && version != 2) {
				throw new IOException("not a forcing state of version 1 or 2: " + file);
			}
			double[] state = new double[in.readInt() + (version == 1 ? 1 : 0)];
			for (int i = 0; i < state.length - (version == 1 ? 1 : 0); i++) {
				state[i] = Double.longBitsToDouble(in.readLong());
			}
			return state;
		}
	}

	private static boolean isVanGenuchten(String[] closures) {
		if (closures == null) {
			return false;
		}
		for (String c : closures) {
			if (c == null || !c.startsWith("Van Genuchten")) {
				return false;
			}
		}
		return true;
	}

	private void takeGrid(SoilGridInputs g) {
		eta = g.eta;
		z = g.z;
		spaceDeltaZ = g.spaceDelta;
		controlVolume = g.controlVolume;
		psiIC = g.psi;
		temperature = g.temperature;
		inEquationStateID = g.equationStateID;
		inParameterID = g.parameterID;
		ks = g.ks;
		thetaS = g.thetaS;
		thetaR = g.thetaR;
		par1SWRC = g.par1SWRC;
		par2SWRC = g.par2SWRC;
		par3SWRC = g.par3SWRC;
		par4SWRC = g.par4SWRC;
		par5SWRC = g.par5SWRC;
		alphaSpecificStorage = g.alphaSS;
		betaSpecificStorage = g.betaSS;
		soilParticlesDensity = g.soilParticlesDensity;
		specificThermalCapacitySoilParticles = g.soilParticlesSpecificHeatCapacity;
		thermalConductivitySoilParticles = g.soilParticlesThermalConductivity;
		meltingTemperature = g.meltingTemperature;
	}

	private static SnowProcesses withStability(SnowProcesses p, StabilityCorrection stability) {
		MoninObukhov.Parameters t = p.turbulence().parameters();
		MoninObukhov turbulence = new MoninObukhov(new MoninObukhov.Parameters(t.windHeight(), t.temperatureHeight(),
				t.roughnessLength(), t.displacementHeight(), stability, t.scalarRoughness(), t.roughnessRatio(),
				t.maxIterations(), t.minimumWindSpeed(), t.maximumResistance(), t.capVapourResistance()));
		return new SnowProcesses(p.equationOfState(), p.surfaceBalance(), turbulence, p.albedo(), p.restoringSnowfall(),
				p.compaction(), p.slopeAngle(), p.percolation(), p.sublimationThickness(), p.restratification(),
				p.precipitation(), p.surfaceCoupling(), p.thinSnow(), p.skin(), p.shortwavePenetration());
	}

	/**
	 * The column {@link #caseColumn} of {@link #caseFile}: its station ID, site,
	 * sensors and terrain go to the parameters, its soil grid is returned.
	 */
	private SoilGridInputs takeCase() throws Exception {
		CaseGeoPackage file = new CaseGeoPackage(Path.of(caseFile));
		CaseGeoPackage.Column column = file.column(caseColumn);
		CaseGeoPackage.Point point = file.point(column.pointId());
		caseForcing = column.forcing();
		int ic = caseInitialCondition > 0 ? caseInitialCondition : column.initialConditionId();
		initialSnow = file.snowInitial(ic).orElse(initialSnow);
		caseSnowSurface = file.snowSurface(point.id());
		stationID = point.id();
		latitude = point.latitude();
		longitude = point.longitude();
		elevation = point.elevation();
		windHeight = point.windHeight();
		temperatureHeight = point.temperatureHeight();
		slope = point.slope();
		skyViewFactor = file.skyViewFactor(point);
		Path folder = file.soilGridFolder(column, caseGrid, ic);
		try {
			return SoilGridInputs.read(folder.toString());
		} finally {
			CaseGeoPackage.delete(folder);
		}
	}

	/** The options of the snow surface given in the .sim; NaN where not given. */
	private SnowSurfaceParameters snowSurfaceOptions() {
		return new SnowSurfaceParameters(snowFreshAlbedoVis, snowFreshAlbedoNir, snowRoughness, snowEmissivity,
				snowfallToRestoreAlbedo);
	}

	/** Cells the restratification of the configuration may hold. */
	private static int restratificationCells(SnowProcesses p) {
		if (p.restratification() instanceof MassCriterionRestratification m) {
			return m.parameters().maxCells();
		}
		if (p.restratification() instanceof GradedThicknessRestratification g) {
			return g.parameters().maxCells();
		}
		return Integer.MAX_VALUE;
	}

	private List<String> inputFileList() {
		List<String> files = new ArrayList<>();
		if (caseFile != null && !caseFile.isBlank()) {
			files.add(caseFile);
		}
		if (soilGridFile != null && !soilGridFile.isBlank() && Files.isRegularFile(Path.of(soilGridFile))) {
			files.add(soilGridFile);
		} else if (soilGridFile != null && !soilGridFile.isBlank() && Files.isDirectory(Path.of(soilGridFile))) {
			try (var stream = Files.list(Path.of(soilGridFile))) {
				stream.filter(Files::isRegularFile).map(Path::toString).sorted().forEach(files::add);
			} catch (IOException e) {
				throw new IllegalStateException("cannot list " + soilGridFile, e);
			}
		}
		if (inputFiles != null) {
			for (String f : inputFiles.split(",")) {
				if (!f.isBlank()) {
					files.add(f.trim());
				}
			}
		}
		return files;
	}

	/**
	 * Code version of the run header (VAL-7): {@link #codeVersion} if given;
	 * otherwise "whetgeo1d " and the {@code git describe --always --dirty --tags}
	 * captured at build time in {@code whetgeo1d-git-version.txt} (profile
	 * {@code git-version} of the pom, active in a git checkout); otherwise the
	 * version in the jar's manifest; otherwise "whetgeo1d (version unknown)".
	 */
	static String version(String codeVersion) {
		if (codeVersion != null && !codeVersion.isBlank()) {
			return codeVersion;
		}
		try (InputStream in = SnowSoilSolver1DMain.class.getResourceAsStream("/whetgeo1d-git-version.txt")) {
			if (in != null) {
				String git = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
				if (!git.isEmpty() && !git.contains(" ")) {
					return "whetgeo1d " + git;
				}
			}
		} catch (IOException e) {
			// fall back to the manifest
		}
		String v = SnowSoilSolver1DMain.class.getPackage().getImplementationVersion();
		return v == null ? "whetgeo1d (version unknown)" : "whetgeo1d " + v;
	}

	private String version() {
		return version(codeVersion);
	}

	/** SHA-256 of bytes, hexadecimal. */
	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	/** SHA-256 of a file, hexadecimal. */
	static String sha256(Path file) {
		try (InputStream in = Files.newInputStream(file)) {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] buffer = new byte[1 << 16];
			int read;
			while ((read = in.read(buffer)) > 0) {
				digest.update(buffer, 0, read);
			}
			return HexFormat.of().formatHex(digest.digest());
		} catch (Exception e) {
			throw new IllegalArgumentException("cannot hash input file " + file, e);
		}
	}

	private static double[] orFill(double[] values, int length, double fill) {
		if (values != null) {
			return values;
		}
		double[] a = new double[length];
		java.util.Arrays.fill(a, fill);
		return a;
	}

	/* -------------------------------------------------------------- forcing */

	/**
	 * Shortwave the surface reflected in the step [W m-2]: the snow albedo of
	 * the step, the bare-soil balance where the solver used one, the ground
	 * albedo otherwise.
	 */
	private double reflected(SnowSoilStepResult result, SurfaceFluxes bareSoil) {
		double incoming = outShortwaveGlobal;
		if (!Double.isNaN(result.albedo())) {
			return result.albedo() * incoming;
		}
		if (bareSoil != null) {
			return Math.max(0.0, incoming - bareSoil.netShortwave());
		}
		return groundAlbedo * incoming;
	}

	private StepForcing forcing(long end) {
		double dt = tTimeStep;
		double ta = required(inAirTemperature, "air temperature") + MELTING_TEMPERATURE;
		double rh = Math.max(0.0, Math.min(1.0, required(inRelativeHumidity, "relative humidity") / 100.0));
		double wind = Math.max(0.0, required(inWindSpeed, "wind speed"));
		double p = value(inPressure);
		if (Double.isNaN(p)) {
			p = StandardAtmosphere.pressure(elevation);
		}

		double jdEnd = site.julianDay(end);
		double jdBegin = jdEnd - dt / 86400.0;
		double jdMid = 0.5 * (jdBegin + jdEnd);
		SolarGeometry.Sun sun = SolarGeometry.sun(jdMid);
		double height = site.height(jdMid, sun);
		boolean daylight = height >= DailyCloudiness.DAYLIGHT_HEIGHT;

		double direct = value(inShortwaveDirect);
		double diffuse = value(inShortwaveDiffuse);
		double stepTau;
		if (!Double.isNaN(direct) && !Double.isNaN(diffuse)) {
			direct = Math.max(0.0, direct);
			diffuse = Math.max(0.0, diffuse);
			stepTau = clouds.fromBeamAndDiffuse(jdBegin, jdEnd, jdMid, direct, diffuse, p, rh, ta);
		} else if (Double.isNaN(value(inShortwaveGlobal)) && !Double.isNaN(value(inCloudTransmissivity))) {
			// no shortwave measured: GEOtop's clear sky times the given cloud transmissivity
			stepTau = Math.max(0.0, Math.min(1.0, value(inCloudTransmissivity)));
			double global = stepTau * clouds.clearSkyShortwave(jdBegin, jdEnd, jdMid, p, rh, ta);
			double kd = CloudTransmissivity.diffuseFraction(
					stepTau * clouds.atmosphericTransmissivity(jdBegin, jdEnd, jdMid, p, rh, ta));
			diffuse = kd * global;
			direct = global - diffuse;
			diffuse *= skyViewFactor;
		} else {
			double global = Math.max(0.0, required(inShortwaveGlobal, "shortwave (global, or direct and diffuse)"));
			stepTau = clouds.fromGlobal(jdBegin, jdEnd, jdMid, global, p, rh, ta);
			if (Double.isNaN(stepTau) || global <= 0.0) {
				direct = 0.0;
				diffuse = global;
			} else {
				double kd = CloudTransmissivity.diffuseFraction(
						stepTau * clouds.atmosphericTransmissivity(jdBegin, jdEnd, jdMid, p, rh, ta));
				diffuse = kd * global;
				direct = global - diffuse;
			}
			diffuse *= skyViewFactor;
		}
		// the terrain in view reflects what the surface reflected (GEOtop's SWrefl_surr, Surroundings = 0)
		diffuse += (1.0 - skyViewFactor) * reflectedShortwave;
		double cos = Math.sin(height);
		double givenCos = value(inCosIncidence);
		if (!Double.isNaN(givenCos)) {
			cos = givenCos;
		}
		if (direct > 0.0 && cos <= 0.0) {
			// the step holds a sliver of daylight but its middle is below the horizon
			cos = 1e-3;
		}

		double tau = value(inCloudTransmissivity);
		double averaged = cloudiness.add(end, stepTau, daylight);
		if (Double.isNaN(tau)) {
			tau = Double.isNaN(averaged) ? defaultCloudTransmissivity : averaged;
		}
		tau = Math.max(0.0, Math.min(1.0, tau));
		double lw = value(inLongwaveIn);
		if (Double.isNaN(lw)) {
			lw = IncomingLongwave.of(emissivity, ta, rh, p, tau, skyViewFactor);
		}
		outPressure = p;
		outLongwaveIn = lw;
		outCloudTransmissivity = tau;
		outShortwaveGlobal = direct + diffuse;
		SurfaceForcing surface = new SurfaceForcing(direct, diffuse, Math.max(0.0, Math.min(1.0, cos)), lw, ta, rh,
				wind, p, skyViewFactor);

		double rain = value(inRainfall);
		double snow = value(inSnowfall);
		if (Double.isNaN(rain) || Double.isNaN(snow)) {
			double total = Math.max(0.0, required(inPrecipitation, "precipitation (total, or rain and snow)"));
			PrecipitationPartition.Split split = partition.split(total, ta);
			rain = split.rain();
			snow = split.snow();
		}
		// per unit area of the slope
		double projection = Math.cos(Math.toRadians(slope));
		rain = Math.max(0.0, rain) * projection;
		snow = Math.max(0.0, snow) * projection;
		outRainfall = rain;
		outSnowfall = snow;
		double precipitationTemperature = value(inPrecipitationTemperature);
		if (!Double.isNaN(precipitationTemperature)) {
			precipitationTemperature += MELTING_TEMPERATURE;
		}

		double[] soilT = solver.soilTemperatures();
		double evaporation = value(inEvaporation);
		// given for the soil; the solver drops it while snow covers the soil (LINK-2), and keeps it when a
		// melting single layer leaves the soil as the surface of the step
		evaporation = Double.isNaN(evaporation) ? 0.0 : Math.max(0.0, evaporation);
		bareSoilStep = null;
		if (bareSoilTop == BareSoilTop.ENERGY_BALANCE) {
			// resistances at the top cell at the start of the step, where GEOtop restarts its skin
			// (energy.balance.cc:732); the skin itself is coupled by the solver (SURF-2)
			bareSoilStartTemperature = soilT[soilT.length - 1];
			double saturation = 1.0;
			if (topWaterContent != null) {
				double[] theta = topWaterContent.liquid(solver);
				saturation = (theta[theta.length - 1] - topThetaR) / (topThetaS - topThetaR);
			}
			bareSoilStep = bareSoilBalance.atStartOfStep(surface, bareSoilStartTemperature, saturation,
					evaporation / dt);
		}
		TopBoundary top = switch (bareSoilTop) {
		case DIRICHLET -> new TopBoundary.SurfaceTemperature(series(inTopBC, bareSoilTopValue, "bare-soil top")
				+ MELTING_TEMPERATURE);
		case NEUMANN -> TopBoundary.SurfaceFlux.constant(series(inTopBC, bareSoilTopValue, "bare-soil top"));
		case BULK_TRANSFER -> new TopBoundary.SurfaceFlux(bareSoilTransfer * (ta - soilT[soilT.length - 1]),
				-bareSoilTransfer);
		case ENERGY_BALANCE -> {
			BareSoilEnergyBalance.Step step = bareSoilStep;
			BareSoilEnergyBalance soilBalance = bareSoilBalance;
			yield new TopBoundary.SurfaceBalance(t -> step.evaluate(soilBalance, t));
		}
		};
		double bottom = switch (bottomType) {
		case BOTTOM_DIRICHLET -> series(inBottomBC, bottomBCValue, "bottom") + MELTING_TEMPERATURE;
		case BOTTOM_NEUMANN -> series(inBottomBC, bottomBCValue, "bottom");
		default -> 0.0;
		};
		double waterBottom = series(inSoilWaterBottomBC, soilWaterBottomValue, "soil water bottom");
		double[] sinks = null;
		if (evaporation > 0.0) {
			sinks = new double[soilT.length];
			sinks[sinks.length - 1] = evaporation;
		}
		double nearInfrared = Double.isNaN(groundAlbedoNearInfrared) ? groundAlbedo : groundAlbedoNearInfrared;
		TopBoundary overSnow = switch (snowTop) {
		case SURFACE_ENERGY_BALANCE -> null;
		case DIRICHLET -> new TopBoundary.SurfaceTemperature(
				series(inSnowTopBC, snowTopValue, "snow top") + MELTING_TEMPERATURE);
		case NEUMANN -> TopBoundary.SurfaceFlux.constant(series(inSnowTopBC, snowTopValue, "snow top"));
		};
		return new StepForcing(surface, snow, rain, groundAlbedo, nearInfrared, top, bottom, dt, sinks,
				precipitationTemperature, waterBottom, overSnow);
	}

	private void publish(SnowSoilStepResult r) {
		outStepResult = r;
		outSnowWaterEquivalent = r.snowWaterEquivalent();
		outSnowDepth = r.snowDepth();
		outSnowCells = r.snow().size();
		outSoilTemperature = solver.soilTemperatures();
		outSurfaceTemperature = Double.isNaN(r.surfaceTemperature()) ? outSoilTemperature[outSoilTemperature.length - 1]
				: r.surfaceTemperature();
		outSoilSuction = solver.soilSuctions();
		outSoilIce = solver.soilIce();
		outSoilInput = r.soilInputMass();
	}

	private double value(Map<Integer, double[]> series) {
		if (series == null) {
			return Double.NaN;
		}
		double[] v = series.get(stationID);
		if (v == null || v.length == 0 || v[0] == NODATA || Double.isNaN(v[0])) {
			return Double.NaN;
		}
		return v[0];
	}

	private double required(Map<Integer, double[]> series, String name) {
		double v = value(series);
		if (Double.isNaN(v)) {
			throw new IllegalArgumentException(name + " missing at " + inCurrentDate + " (station " + stationID + ")");
		}
		return v;
	}

	private double series(Map<Integer, double[]> series, double constant, String name) {
		double v = value(series);
		if (!Double.isNaN(v)) {
			return v;
		}
		if (Double.isNaN(constant)) {
			throw new IllegalArgumentException(name + " condition has no value at " + inCurrentDate);
		}
		return constant;
	}

	private static long epochSeconds(String date) {
		if (date == null) {
			throw new IllegalArgumentException("inCurrentDate is not set");
		}
		return LocalDateTime.parse(date.trim(), DATE).toEpochSecond(ZoneOffset.UTC);
	}
}
