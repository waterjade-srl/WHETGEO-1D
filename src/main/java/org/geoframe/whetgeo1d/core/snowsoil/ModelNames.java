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

import java.util.Locale;
import java.util.Map;

/**
 * Names of models and options, as written in a {@code .sim} file or a case,
 * turned into enum constants.
 * <p>
 * A name matches a constant when the two agree ignoring case, spaces and
 * punctuation: {@code "Van Genuchten Dall Amico"} is
 * {@code VAN_GENUCHTEN_DALL_AMICO}, {@code "Bottom No Gradient"} is
 * {@code BOTTOM_NO_GRADIENT}. The short names that the closure-equation
 * factories accepted before they took enums ({@code "Cosenza"},
 * {@code "Water"}, {@code "VG"}, ...) are accepted too, so that existing
 * {@code .sim} files and cases keep working.
 */
public final class ModelNames {

	/** Former short names, normalised, and the constant name they stand for. */
	private static final Map<String, String> ALIASES = Map.of(
			"vg", "VAN_GENUCHTEN",
			"bc", "BROOKS_COREY",
			"mualemvg", "MUALEM_VAN_GENUCHTEN",
			"mualembc", "MUALEM_BROOKS_COREY",
			"mualemkosugy", "MUALEM_KOSUGI",
			"cosenza", "SOIL_THERMAL_CONDUCTIVITY_COSENZA",
			"water", "WATER_THERMAL_CONDUCTIVITY",
			"maximum", "MAX",
			"minimum", "MIN");

	private ModelNames() {
	}

	/**
	 * The constant of {@code type} that {@code name} stands for.
	 *
	 * @throws IllegalArgumentException if no constant matches
	 */
	public static <E extends Enum<E>> E parse(Class<E> type, String name) {
		if (name == null) {
			throw new IllegalArgumentException("no " + type.getSimpleName() + " given");
		}
		String key = normalize(name);
		String alias = ALIASES.get(key);
		for (E constant : type.getEnumConstants()) {
			if (normalize(constant.name()).equals(key) || normalize(constant.toString()).equals(key)
					|| constant.name().equals(alias)) {
				return constant;
			}
		}
		throw new IllegalArgumentException("unknown " + type.getSimpleName() + ": " + name);
	}

	/** {@link #parse} of each name. */
	@SuppressWarnings("unchecked")
	public static <E extends Enum<E>> E[] parseAll(Class<E> type, String[] names) {
		E[] result = (E[]) java.lang.reflect.Array.newInstance(type, names.length);
		for (int k = 0; k < names.length; k++) {
			result[k] = parse(type, names[k]);
		}
		return result;
	}

	private static String normalize(String name) {
		return name.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
	}
}
