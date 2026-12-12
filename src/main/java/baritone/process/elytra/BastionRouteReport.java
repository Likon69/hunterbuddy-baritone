/*
 * This file is part of Baritone.
 *
 * Baritone is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Baritone is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Baritone.  If not, see <https://www.gnu.org/licenses/>.
 */

package baritone.process.elytra;

import java.util.Locale;
import java.util.Set;

final class BastionRouteReport {
    private BastionRouteReport() {}

    static void written(BastionVolume volume) {
        BastionLogThrottle.log("written" + volume.id(), String.format(Locale.ROOT,
                "bastion zone #%d written into the search context: %dx%dx%d blocks, margin included",
                volume.id(), volume.sizeX(), volume.sizeY(), volume.sizeZ()));
    }

    static void proximity(int id, String state) {
        BastionLogThrottle.log("proximity" + id, "bastion zone #" + id + ": " + state);
    }

    static void pathInvalidated(int id) {
        BastionLogThrottle.log("invalidated" + id, "bastion zone #" + id + ": the path crosses it, recalculation requested");
    }

    static void noMargin() {
        BastionLogThrottle.log("noMargin", "bastion search failed with the margin: searching again with margin 0, for this path only");
    }

    static void throughZones(Set<Integer> ids) {
        BastionLogThrottle.log("throughZones" + ids, "bastion zones " + ids + ": no other route, the full map path goes through them, "
                + "accepted for this path only");
    }

    static void released(String what) {
        BastionLogThrottle.log("released" + what, "bastion " + what + " released: zones back to their current volume");
    }

    static void staleChunks(int chunks) {
        BastionLogThrottle.log("stale", "bastion obstacle removal in " + chunks
                + " chunks the client no longer has: the mirror cannot drop a single chunk, they keep the old obstacle "
                + "until they are packed again");
    }

    static void writeStats(int writes, long calls, double averageMs, double worstMs) {
        BastionLogThrottle.log("writeStats", String.format(Locale.ROOT,
                "bastion obstacle writes: %d chunk parts, %d setBlock calls, average %.3f ms, worst %.3f ms",
                writes, calls, averageMs, worstMs));
    }
}
