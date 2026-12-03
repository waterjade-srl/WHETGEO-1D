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
package org.geoframe.whetgeo1d.core.utils;

/**
 * Helper class for enums.
 * 
 * @author Andrea Antonello
 */
public final class EnumUtils {

    private EnumUtils() {
    }

    public static <E extends Enum<E>> E fromString(Class<E> enumClass, String value) {
        if (value == null) {
            throw new IllegalArgumentException("Value cannot be null");
        }

        String normalized = normalize(value);

        for (E constant : enumClass.getEnumConstants()) {
            if (normalize(constant.name()).equals(normalized)
                    || normalize(constant.toString()).equals(normalized)) {
                return constant;
            }
        }

        throw new IllegalArgumentException("Unknown " + enumClass.getSimpleName() + ": " + value);
    }

    private static String normalize(String value) {
        return value.trim()
                .replace("_", "")
                .replace("-", "")
                .replace(" ", "")
                .toLowerCase();
    }
}