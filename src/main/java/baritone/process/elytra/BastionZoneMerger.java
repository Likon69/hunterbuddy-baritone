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

import java.util.ArrayList;
import java.util.List;

final class BastionZoneMerger {
    private BastionZoneMerger() {}

    record Result(List<BastionZone> zones, int refused) {}

    static List<BastionZone> cluster(List<BastionBlock> blocks, int gap, int maxSize) {
        final List<BastionZone> singles = new ArrayList<>();
        for (BastionBlock block : blocks) {
            singles.add(BastionZone.of(block));
        }
        return merge(singles, gap, maxSize).zones();
    }

    static Result merge(List<BastionZone> pieces, int gap, int maxSize) {
        final List<BastionZone> sorted = new ArrayList<>(pieces);
        sorted.sort(BastionZone.ORDER);
        final List<BastionZone> zones = new ArrayList<>();
        for (BastionZone piece : sorted) {
            BastionZone grown = piece;
            int index;
            while ((index = joinable(zones, grown, gap, maxSize)) >= 0) {
                grown = grown.mergedWith(zones.remove(index));
            }
            zones.add(grown);
        }
        return new Result(zones, refused(zones, gap, maxSize));
    }

    private static int joinable(List<BastionZone> zones, BastionZone zone, int gap, int maxSize) {
        for (int i = 0; i < zones.size(); i++) {
            if (zones.get(i).within(zone, gap) && zones.get(i).fitsWith(zone, maxSize)) {
                return i;
            }
        }
        return -1;
    }

    private static int refused(List<BastionZone> zones, int gap, int maxSize) {
        int refused = 0;
        for (int i = 0; i < zones.size(); i++) {
            for (int j = i + 1; j < zones.size(); j++) {
                if (zones.get(i).within(zones.get(j), gap) && !zones.get(i).fitsWith(zones.get(j), maxSize)) {
                    refused++;
                }
            }
        }
        return refused;
    }
}
