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

import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

record BastionZone(int id, int minX, int minY, int minZ, int maxX, int maxY, int maxZ,
                   Map<Block, Integer> materials, long detectedAtMs) {
    static final Comparator<BastionZone> ORDER = Comparator.comparingInt(BastionZone::minX)
            .thenComparingInt(BastionZone::minY).thenComparingInt(BastionZone::minZ)
            .thenComparingInt(BastionZone::maxX).thenComparingInt(BastionZone::maxY).thenComparingInt(BastionZone::maxZ);

    static BastionZone of(BastionBlock block) {
        return new BastionZone(0, block.x(), block.y(), block.z(), block.x(), block.y(), block.z(),
                Map.of(block.block(), 1), 0L);
    }

    int blocks() {
        int total = 0;
        for (int count : this.materials.values()) {
            total += count;
        }
        return total;
    }

    int sizeX() {
        return this.maxX - this.minX + 1;
    }

    int sizeY() {
        return this.maxY - this.minY + 1;
    }

    int sizeZ() {
        return this.maxZ - this.minZ + 1;
    }

    long volume() {
        return (long) sizeX() * sizeY() * sizeZ();
    }

    boolean within(BastionZone other, int gap) {
        return this.minX - gap <= other.maxX && other.minX - gap <= this.maxX
                && this.minY - gap <= other.maxY && other.minY - gap <= this.maxY
                && this.minZ - gap <= other.maxZ && other.minZ - gap <= this.maxZ;
    }

    boolean fitsWith(BastionZone other, int maxSize) {
        return Math.max(this.maxX, other.maxX) - Math.min(this.minX, other.minX) + 1 <= maxSize
                && Math.max(this.maxY, other.maxY) - Math.min(this.minY, other.minY) + 1 <= maxSize
                && Math.max(this.maxZ, other.maxZ) - Math.min(this.minZ, other.minZ) + 1 <= maxSize;
    }

    boolean intersects(BastionZone other) {
        return within(other, -1);
    }

    BastionZone mergedWith(BastionZone other) {
        final Map<Block, Integer> sum = new HashMap<>(this.materials);
        other.materials.forEach((block, count) -> sum.merge(block, count, Integer::sum));
        return new BastionZone(this.id,
                Math.min(this.minX, other.minX), Math.min(this.minY, other.minY), Math.min(this.minZ, other.minZ),
                Math.max(this.maxX, other.maxX), Math.max(this.maxY, other.maxY), Math.max(this.maxZ, other.maxZ),
                Map.copyOf(sum), Math.min(this.detectedAtMs, other.detectedAtMs));
    }

    BastionZone withId(int newId, long newDetectedAtMs) {
        return new BastionZone(newId, this.minX, this.minY, this.minZ, this.maxX, this.maxY, this.maxZ,
                this.materials, newDetectedAtMs);
    }

    AABB box(int margin) {
        return new AABB(this.minX - margin, this.minY - margin, this.minZ - margin,
                this.maxX + 1 + margin, this.maxY + 1 + margin, this.maxZ + 1 + margin);
    }
}
