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

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

record BastionVolume(int id, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, AABB box) {
    static BastionVolume of(BastionZone zone, int margin) {
        return new BastionVolume(zone.id(), zone.minX() - margin, zone.minY() - margin, zone.minZ() - margin,
                zone.maxX() + margin, zone.maxY() + margin, zone.maxZ() + margin, zone.box(margin));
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

    boolean covers(BastionVolume other) {
        return this.minX <= other.minX && this.minY <= other.minY && this.minZ <= other.minZ
                && this.maxX >= other.maxX && this.maxY >= other.maxY && this.maxZ >= other.maxZ;
    }

    boolean overlapsChunk(int chunkX, int chunkZ) {
        return this.minX <= (chunkX << 4) + 15 && this.maxX >= chunkX << 4
                && this.minZ <= (chunkZ << 4) + 15 && this.maxZ >= chunkZ << 4;
    }

    BastionVolume inChunk(int chunkX, int chunkZ) {
        return new BastionVolume(this.id, Math.max(this.minX, chunkX << 4), this.minY, Math.max(this.minZ, chunkZ << 4),
                Math.min(this.maxX, (chunkX << 4) + 15), this.maxY, Math.min(this.maxZ, (chunkZ << 4) + 15), this.box);
    }

    boolean blocksSegment(Vec3 from, Vec3 to) {
        return !this.box.contains(from) && this.box.clip(from, to).isPresent();
    }

    boolean touchesSegment(Vec3 from, Vec3 to) {
        return this.box.contains(from) || this.box.clip(from, to).isPresent();
    }

    boolean blocksMotion(AABB swept, Vec3 start) {
        return !this.box.contains(start) && this.box.intersects(swept);
    }
}
