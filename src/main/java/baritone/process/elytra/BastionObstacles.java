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

import dev.babbaj.pathfinder.Octree;

import java.util.List;

final class BastionObstacles {
    private final List<BastionVolume> volumes;
    private final BastionWriteStats stats;

    BastionObstacles(List<BastionVolume> volumes, BastionWriteStats stats) {
        this.volumes = volumes;
        this.stats = stats;
    }

    void writeInto(long chunk, int chunkX, int chunkZ, int minY, int maxHeight) {
        final long start = System.nanoTime();
        int calls = 0;
        for (BastionVolume volume : this.volumes) {
            if (!volume.overlapsChunk(chunkX, chunkZ)) {
                continue;
            }
            final int x1 = Math.min(volume.maxX(), (chunkX << 4) + 15);
            final int z1 = Math.min(volume.maxZ(), (chunkZ << 4) + 15);
            final int y1 = Math.min(volume.maxY() - minY, maxHeight - 1);
            for (int x = Math.max(volume.minX(), chunkX << 4); x <= x1; x++) {
                for (int z = Math.max(volume.minZ(), chunkZ << 4); z <= z1; z++) {
                    for (int y = Math.max(volume.minY() - minY, 0); y <= y1; y++) {
                        Octree.setBlock(chunk, x & 15, y, z & 15, true);
                        calls++;
                    }
                }
            }
        }
        if (calls > 0) {
            this.stats.record(calls, (System.nanoTime() - start) / 1.0e6);
        }
    }

    boolean covers(int x, int y, int z) {
        for (BastionVolume volume : this.volumes) {
            if (volume.box().contains(x + 0.5, y + 0.5, z + 0.5)) {
                return true;
            }
        }
        return false;
    }
}
