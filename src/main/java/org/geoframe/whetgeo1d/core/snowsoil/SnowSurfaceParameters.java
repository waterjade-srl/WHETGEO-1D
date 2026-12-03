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
package org.geoframe.whetgeo1d.core.snowsoil;

import org.geoframe.whetgeo1d.snow.surface.MoninObukhov;
import org.geoframe.whetgeo1d.snow.surface.SnowAlbedo;
import org.geoframe.whetgeo1d.snow.surface.SurfaceEnergyBalance;

/**
 * The parameters of the snow surface that belong to a site rather than to a
 * configuration: fresh-snow albedo, roughness, emissivity and the snowfall that
 * restores the albedo. Each one replaces the value of the configuration and
 * leaves everything else as it is, so that the recommended configuration can
 * take a site's own values without turning into the fidelity one. A NaN value
 * is not given: the configuration's stays.
 *
 * @param freshAlbedoVisible      albedo of fresh snow in the visible [-]
 *                                (GEOtop {@code FreshSnowReflVis})
 * @param freshAlbedoNearInfrared albedo of fresh snow in the near infrared [-]
 *                                (GEOtop {@code FreshSnowReflNIR})
 * @param roughness               aerodynamic roughness length of snow [m]
 *                                (GEOtop {@code SnowRoughness}, in mm)
 * @param emissivity              longwave emissivity of snow [-] (GEOtop
 *                                {@code SnowEmissiv})
 * @param restoringSnowfall       snowfall that restores the fresh-snow albedo
 *                                [kg m-2] (GEOtop
 *                                {@code MinPrecToRestoreFreshSnowAlbedo}, mm)
 */
public record SnowSurfaceParameters(double freshAlbedoVisible, double freshAlbedoNearInfrared, double roughness,
		double emissivity, double restoringSnowfall) {

	/** Nothing given. */
	public static final SnowSurfaceParameters NONE = new SnowSurfaceParameters(Double.NaN, Double.NaN, Double.NaN,
			Double.NaN, Double.NaN);

	public SnowSurfaceParameters {
		requireFraction(freshAlbedoVisible, "freshAlbedoVisible");
		requireFraction(freshAlbedoNearInfrared, "freshAlbedoNearInfrared");
		requireFraction(emissivity, "emissivity");
		requirePositive(roughness, "roughness");
		requirePositive(restoringSnowfall, "restoringSnowfall");
	}

	/** Whether no parameter is given. */
	public boolean isEmpty() {
		return Double.isNaN(freshAlbedoVisible) && Double.isNaN(freshAlbedoNearInfrared) && Double.isNaN(roughness)
				&& Double.isNaN(emissivity) && Double.isNaN(restoringSnowfall);
	}

	/** These parameters, with those of {@code other} where these are not given. */
	public SnowSurfaceParameters orElse(SnowSurfaceParameters other) {
		return new SnowSurfaceParameters(or(freshAlbedoVisible, other.freshAlbedoVisible),
				or(freshAlbedoNearInfrared, other.freshAlbedoNearInfrared), or(roughness, other.roughness),
				or(emissivity, other.emissivity), or(restoringSnowfall, other.restoringSnowfall));
	}

	/** The processes with the parameters given replacing theirs; the same object when none is given. */
	public SnowProcesses apply(SnowProcesses p) {
		if (isEmpty()) {
			return p;
		}
		SnowAlbedo.Parameters a = p.albedo().parameters();
		SnowAlbedo albedo = new SnowAlbedo(new SnowAlbedo.Parameters(or(freshAlbedoVisible, a.freshVisible()),
				or(freshAlbedoNearInfrared, a.freshNearInfrared()), a.ageingVisible(), a.ageingNearInfrared(),
				a.extinctionDepth(), a.thinSnowDecay()));
		SurfaceEnergyBalance.Parameters b = p.surfaceBalance();
		SurfaceEnergyBalance.Parameters balance = new SurfaceEnergyBalance.Parameters(or(emissivity, b.emissivity()),
				b.latentHeat(), b.saturation(), b.freezeAirProperties());
		MoninObukhov.Parameters t = p.turbulence().parameters();
		MoninObukhov turbulence = Double.isNaN(roughness) ? p.turbulence()
				: new MoninObukhov(new MoninObukhov.Parameters(t.windHeight(), t.temperatureHeight(), roughness,
						t.displacementHeight(), t.stability(), t.scalarRoughness(), t.roughnessRatio(),
						t.maxIterations(), t.minimumWindSpeed(), t.maximumResistance(), t.capVapourResistance()));
		return new SnowProcesses(p.equationOfState(), balance, turbulence, albedo,
				or(restoringSnowfall, p.restoringSnowfall()), p.compaction(), p.slopeAngle(), p.percolation(),
				p.sublimationThickness(), p.restratification(), p.precipitation(), p.surfaceCoupling(), p.thinSnow(),
				p.skin(), p.shortwavePenetration());
	}

	private static double or(double value, double fallback) {
		return Double.isNaN(value) ? fallback : value;
	}

	private static void requireFraction(double value, String name) {
		if (!Double.isNaN(value) && !(value >= 0.0 && value <= 1.0)) {
			throw new IllegalArgumentException(name + " must be in [0, 1], got " + value);
		}
	}

	private static void requirePositive(double value, String name) {
		if (!Double.isNaN(value) && !(value > 0.0 && Double.isFinite(value))) {
			throw new IllegalArgumentException(name + " must be positive and finite, got " + value);
		}
	}
}
