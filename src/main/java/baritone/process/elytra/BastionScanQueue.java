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

import baritone.api.utils.IPlayerContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Queue;
import java.util.Set;
import java.util.function.Consumer;

final class BastionScanQueue {
    private static final long BUDGET_NANOS = 2_000_000L;

    private final Set<Long> urgent = new LinkedHashSet<>();
    private final Queue<Long> ring = new ArrayDeque<>();
    private BastionChunkScan current;
    private ChunkPos center;
    private int radius;
    private int nextRing;
    private boolean started;

    boolean started() {
        return this.started;
    }

    void startSweep(ChunkPos center, int radius) {
        this.center = center;
        this.radius = radius;
        this.nextRing = 0;
        this.started = true;
    }

    void enqueue(long chunkKey) {
        this.urgent.add(chunkKey);
    }

    void run(IPlayerContext ctx, BastionMemory memory, Consumer<BastionChunkScan> done) {
        final long deadline = System.nanoTime() + BUDGET_NANOS;
        do {
            if (this.current == null) {
                this.current = this.next(ctx, memory);
                if (this.current == null) {
                    return;
                }
            }
            if (this.current.step(deadline)) {
                final BastionChunkScan finished = this.current;
                this.current = null;
                done.accept(finished);
            }
        } while (System.nanoTime() < deadline);
    }

    void reset() {
        this.urgent.clear();
        this.ring.clear();
        this.current = null;
        this.started = false;
    }

    private BastionChunkScan next(IPlayerContext ctx, BastionMemory memory) {
        while (true) {
            final boolean forced = !this.urgent.isEmpty();
            final Long key = forced ? this.pollUrgent() : this.pollRing();
            if (key == null) {
                return null;
            }
            if (!forced && memory.isAnalysed(key)) {
                continue;
            }
            final LevelChunk chunk = ctx.world().getChunkSource().getChunk(ChunkPos.getX(key), ChunkPos.getZ(key), false);
            if (chunk != null && !chunk.isEmpty()) {
                return new BastionChunkScan(chunk);
            }
        }
    }

    private Long pollUrgent() {
        final Iterator<Long> first = this.urgent.iterator();
        final Long key = first.next();
        first.remove();
        return key;
    }

    private Long pollRing() {
        while (this.ring.isEmpty() && this.nextRing <= this.radius) {
            this.fillRing(this.nextRing++);
        }
        return this.ring.poll();
    }

    private void fillRing(int d) {
        for (int dx = -d; dx <= d; dx++) {
            for (int dz = -d; dz <= d; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) == d) {
                    this.ring.add(ChunkPos.asLong(this.center.x + dx, this.center.z + dz));
                }
            }
        }
    }
}
