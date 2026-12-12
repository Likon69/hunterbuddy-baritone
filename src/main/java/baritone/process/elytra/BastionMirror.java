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

import baritone.api.event.events.BlockChangeEvent;
import baritone.api.utils.IPlayerContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

public final class BastionMirror {
    private static final int FILL_RADIUS_CHUNKS = 40;

    private final NetherPathfinderContext context;
    private final BastionWriter writer;

    public BastionMirror(IPlayerContext ctx, NetherPathfinderContext npf) {
        this.context = new NetherPathfinderContext(npf.getSeed(), null, ctx.world());
        this.writer = new BastionWriter(ctx, this.context, this.context::queueForPacking);
        this.fill(ctx);
    }

    BastionWriter writer() {
        return this.writer;
    }

    void claim() {
        this.context.renounce();
    }

    public void feed(LevelChunk chunk) {
        this.context.queueForPacking(chunk);
    }

    public void blockChanged(BlockChangeEvent event) {
        this.context.queueBlockUpdate(event);
    }

    public void culled(int chunkX, int chunkZ, int distance) {
        this.context.queueCacheCulling(chunkX, chunkZ, distance);
    }

    public void destroy() {
        this.context.destroy();
    }

    private void fill(IPlayerContext ctx) {
        final ChunkPos center = ctx.player().chunkPosition();
        for (int x = center.x - FILL_RADIUS_CHUNKS; x <= center.x + FILL_RADIUS_CHUNKS; x++) {
            for (int z = center.z - FILL_RADIUS_CHUNKS; z <= center.z + FILL_RADIUS_CHUNKS; z++) {
                final LevelChunk chunk = ctx.world().getChunkSource().getChunk(x, z, false);
                if (chunk != null && !chunk.isEmpty()) {
                    this.context.queueForPacking(chunk);
                }
            }
        }
    }
}
