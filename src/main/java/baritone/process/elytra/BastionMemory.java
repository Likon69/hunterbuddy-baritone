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

import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class BastionMemory {
    private final Map<Long, List<BastionZone>> piecesByChunk = new HashMap<>();
    private final Set<Long> analysed = new HashSet<>();

    boolean isAnalysed(long chunkKey) {
        return this.analysed.contains(chunkKey);
    }

    boolean record(long chunkKey, List<BastionZone> pieces) {
        this.analysed.add(chunkKey);
        if (pieces == null) {
            return this.piecesByChunk.remove(chunkKey) != null;
        }
        return !pieces.equals(this.piecesByChunk.put(chunkKey, pieces));
    }

    boolean forgetBeyond(ChunkPos center, long chunks) {
        final long maxDistSq = chunks * chunks;
        this.analysed.removeIf(key -> distSq(key, center) > maxDistSq);
        return this.piecesByChunk.keySet().removeIf(key -> distSq(key, center) > maxDistSq);
    }

    List<BastionZone> pieces() {
        final List<BastionZone> all = new ArrayList<>();
        this.piecesByChunk.values().forEach(all::addAll);
        all.sort(BastionZone.ORDER);
        return all;
    }

    void clear() {
        this.piecesByChunk.clear();
        this.analysed.clear();
    }

    private static long distSq(long chunkKey, ChunkPos center) {
        final long dx = ChunkPos.getX(chunkKey) - center.x;
        final long dz = ChunkPos.getZ(chunkKey) - center.z;
        return dx * dx + dz * dz;
    }
}
