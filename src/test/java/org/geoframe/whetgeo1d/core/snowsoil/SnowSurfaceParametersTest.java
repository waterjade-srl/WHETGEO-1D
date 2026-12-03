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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.geoframe.whetgeo1d.core.snowsoil.fidelity.GeotopSnowParameters;
import org.geoframe.whetgeo1d.snow.SnowEquationOfState;
import org.geoframe.whetgeo1d.snow.surface.SnowAlbedo;
import org.junit.Test;

/** Each parameter of the snow surface replaces its own value and leaves the configuration as it is. */
public class SnowSurfaceParametersTest {

	private static final double NaN = Double.NaN;
	private final SnowEquationOfState eos = new SnowEquationOfState(1e5);
	private final SnowProcesses recommended = SnowProcesses.recommended(eos, 2.0, 2.0);

	@Test
	public void nothingGivenIsTheSameProcesses() {
		assertSame(recommended, SnowSurfaceParameters.NONE.apply(recommended));
		assertTrue(SnowSurfaceParameters.NONE.isEmpty());
	}

	@Test
	public void albedoChangesOnlyTheFreshVisible() {
		SnowProcesses p = new SnowSurfaceParameters(0.95, NaN, NaN, NaN, NaN).apply(recommended);
		SnowAlbedo.Parameters a = p.albedo().parameters(), r = recommended.albedo().parameters();
		assertEquals(0.95, a.freshVisible(), 0.0);
		assertEquals(r.freshNearInfrared(), a.freshNearInfrared(), 0.0);
		assertEquals(r.ageingVisible(), a.ageingVisible(), 0.0);
		assertEquals(r.extinctionDepth(), a.extinctionDepth(), 0.0);
		assertUnchangedElsewhere(p);
		assertSame(recommended.turbulence(), p.turbulence());
		assertEquals(recommended.surfaceBalance(), p.surfaceBalance());
		assertEquals(recommended.restoringSnowfall(), p.restoringSnowfall(), 0.0);
	}

	@Test
	public void roughnessEmissivityAndRestoringSnowfall() {
		SnowProcesses p = new SnowSurfaceParameters(NaN, 0.7, 0.002, 0.97, 5.0).apply(recommended);
		assertEquals(0.7, p.albedo().parameters().freshNearInfrared(), 0.0);
		assertEquals(0.002, p.turbulence().parameters().roughnessLength(), 0.0);
		assertEquals(recommended.turbulence().parameters().stability(), p.turbulence().parameters().stability());
		assertEquals(recommended.turbulence().parameters().windHeight(), p.turbulence().parameters().windHeight(), 0.0);
		assertEquals(0.97, p.surfaceBalance().emissivity(), 0.0);
		assertEquals(recommended.surfaceBalance().latentHeat(), p.surfaceBalance().latentHeat());
		assertEquals(5.0, p.restoringSnowfall(), 0.0);
		assertUnchangedElsewhere(p);
	}

	/** The recommended configuration stays recommended: layering, compaction, percolation and the rest. */
	private void assertUnchangedElsewhere(SnowProcesses p) {
		assertSame(recommended.restratification(), p.restratification());
		assertSame(recommended.compaction(), p.compaction());
		assertSame(recommended.percolation(), p.percolation());
		assertSame(recommended.thinSnow(), p.thinSnow());
		assertEquals(recommended.skin(), p.skin());
		assertEquals(recommended.shortwavePenetration(), p.shortwavePenetration());
		assertEquals(recommended.precipitation(), p.precipitation());
		assertEquals(recommended.slopeAngle(), p.slopeAngle(), 0.0);
	}

	@Test
	public void givenValuesWinOverTheOthers() {
		SnowSurfaceParameters options = new SnowSurfaceParameters(0.95, NaN, NaN, NaN, NaN);
		SnowSurfaceParameters site = new SnowSurfaceParameters(0.85, 0.6, 0.001, NaN, NaN);
		SnowSurfaceParameters both = options.orElse(site);
		assertEquals(0.95, both.freshAlbedoVisible(), 0.0);
		assertEquals(0.6, both.freshAlbedoNearInfrared(), 0.0);
		assertEquals(0.001, both.roughness(), 0.0);
		assertTrue(Double.isNaN(both.emissivity()));
	}

	/** The option given after geotopSnowParameters wins over its keyword, as in SnowSoilSolver1DMain. */
	@Test
	public void optionOverGeotopKeyword() {
		SnowProcesses geotop = GeotopSnowParameters.parse("FreshSnowReflVis=0.8, MinPrecToRestoreFreshSnowAlbedo=7")
				.apply(SnowProcesses.geotop(eos, 2.0, 2.0));
		assertEquals(0.8, geotop.albedo().parameters().freshVisible(), 0.0);
		assertEquals(7.0, geotop.restoringSnowfall(), 0.0);
		SnowProcesses p = new SnowSurfaceParameters(0.95, NaN, NaN, NaN, NaN).apply(geotop);
		assertEquals(0.95, p.albedo().parameters().freshVisible(), 0.0);
		assertEquals(7.0, p.restoringSnowfall(), 0.0);
	}

	@Test
	public void outOfRangeIsAnError() {
		assertThrows(IllegalArgumentException.class, () -> new SnowSurfaceParameters(1.2, NaN, NaN, NaN, NaN));
		assertThrows(IllegalArgumentException.class, () -> new SnowSurfaceParameters(NaN, NaN, 0.0, NaN, NaN));
		assertThrows(IllegalArgumentException.class, () -> new SnowSurfaceParameters(NaN, NaN, NaN, -0.1, NaN));
		assertThrows(IllegalArgumentException.class, () -> new SnowSurfaceParameters(NaN, NaN, NaN, NaN, 0.0));
	}
}
