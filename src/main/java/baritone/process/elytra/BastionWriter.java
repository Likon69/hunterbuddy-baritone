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
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

final class BastionWriter {
    private final IPlayerContext ctx;
    private final NetherPathfinderContext context;
    private final Consumer<LevelChunk> repack;
    private final BastionWriteStats writeStats = new BastionWriteStats();
    private volatile List<BastionVolume> applied = List.of();

    BastionWriter(IPlayerContext ctx, NetherPathfinderContext context, Consumer<LevelChunk> repack) {
        this.ctx = ctx;
        this.context = context;
        this.repack = repack;
    }

    NetherPathfinderContext context() {
        return this.context;
    }

    List<BastionVolume> applied() {
        return this.applied;
    }

    CompletableFuture<Void> whenWritten() {
        return this.context.whenWritten();
    }

    void write(List<BastionVolume> next) {
        final List<BastionVolume> old = this.applied;
        this.applied = next;
        this.context.setObstacles(new BastionObstacles(next, this.writeStats));
        final LongOpenHashSet clean = changedChunks(old, next);
        final LongOpenHashSet added = changedChunks(next, old);
        clean.addAll(added);
        int stale = 0;
        for (LongIterator it = clean.iterator(); it.hasNext(); ) {
            final long key = it.nextLong();
            final LevelChunk chunk = this.loaded(key);
            if (chunk != null) {
                this.repack.accept(chunk);
            } else {
                this.context.queueObstacles(ChunkPos.getX(key), ChunkPos.getZ(key));
                stale++;
            }
        }
        if (stale > 0) {
            BastionRouteReport.staleChunks(stale);
        }
        for (BastionVolume volume : next) {
            if (!old.contains(volume)) {
                BastionRouteReport.written(volume);
            }
        }
    }

    private LevelChunk loaded(long key) {
        final LevelChunk chunk = this.ctx.world().getChunkSource().getChunk(ChunkPos.getX(key), ChunkPos.getZ(key), false);
        return chunk != null && !chunk.isEmpty() ? chunk : null;
    }

    private static LongOpenHashSet changedChunks(List<BastionVolume> from, List<BastionVolume> by) {
        final LongOpenHashSet chunks = new LongOpenHashSet();
        for (BastionVolume volume : from) {
            if (by.stream().anyMatch(other -> other.covers(volume))) {
                continue;
            }
            for (int x = volume.minX() >> 4; x <= volume.maxX() >> 4; x++) {
                for (int z = volume.minZ() >> 4; z <= volume.maxZ() >> 4; z++) {
                    final BastionVolume part = volume.inChunk(x, z);
                    if (by.stream().noneMatch(other -> other.covers(part))) {
                        chunks.add(ChunkPos.asLong(x, z));
                    }
                }
            }
        }
        return chunks;
    }
}
