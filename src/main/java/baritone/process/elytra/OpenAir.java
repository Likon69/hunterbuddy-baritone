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
import baritone.pathing.movement.MovementHelper;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;

/**
 * The one measure of how open a spot is: how many cells of air are connected to it, counted up to a cap. Reaching a
 * chunk that is not loaded counts as open (there is more beyond), so only air that is fully enclosed by loaded blocks
 * reads small. Every cell a flood visits is remembered with its result, so a region is flooded once however many
 * spots in it are asked about. A flood can be taken up again where it stopped ({@link Flood#advance}), so no tick has
 * to be spent on a whole one. Meant for one search on the game thread: make a new one for the next.
 */
public final class OpenAir {

    /** The number of connected air cells from which a region is open: not a pocket, not another cave. */
    public static final int OPEN_CELLS = 1500;
    /** The default cap: the volume is counted up to this many cells. */
    public static final int CAP = 4000;
    /** What {@link #volumeStep} answers while the flood it is running is not done. */
    public static final int PENDING = -1;
    /** Samples of the local box: every other cell of a 9x9x9 box, 5 per side. */
    public static final int LOCAL_SAMPLES = 125;
    /** The memory of measured cells is dropped when it grows past this many cells. */
    private static final int MEMO_LIMIT = 400_000;
    private static final int LOCAL_CENTER_HEIGHT = 3;
    private static final int[][] STEPS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private final IPlayerContext ctx;
    private final int cap;
    private final Long2IntOpenHashMap known = new Long2IntOpenHashMap();
    private Flood pending;
    private long pendingStart;
    private int floods;

    public OpenAir(IPlayerContext ctx) {
        this(ctx, CAP);
    }

    public OpenAir(IPlayerContext ctx, int cap) {
        this.ctx = ctx;
        this.cap = cap;
    }

    /** How many floods this measure has started, for the journal. */
    public int floods() {
        return this.floods;
    }

    /** A flood that goes on across ticks: the air connected to a spot, up to a limit. */
    public final class Flood {
        private final LongOpenHashSet seen = new LongOpenHashSet();
        private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        private final int limit;
        private final BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        private boolean saturated;
        private boolean done;

        private Flood(int x, int y, int z, int limit) {
            this.limit = limit;
            if (passable(this.mut.set(x, y, z))) {
                final long start = BlockPos.asLong(x, y, z);
                this.seen.add(start);
                this.queue.enqueue(start);
            } else {
                this.done = true;
            }
        }

        /** Goes on until done or the deadline ({@link System#nanoTime}) passes; true when done. */
        public boolean advance(long deadlineNanos) {
            int cells = 0;
            while (!this.done) {
                if (this.queue.isEmpty()) {
                    this.done = true;
                    break;
                }
                this.expand(BlockPos.of(this.queue.dequeueLong()));
                if (this.saturated) {
                    this.done = true;
                    break;
                }
                if ((++cells & 31) == 0 && System.nanoTime() >= deadlineNanos) {
                    return false;
                }
            }
            return true;
        }

        private void expand(BlockPos cell) {
            for (int[] step : STEPS) {
                final int nx = cell.getX() + step[0];
                final int ny = cell.getY() + step[1];
                final int nz = cell.getZ() + step[2];
                if (ny < OpenAir.this.ctx.world().getMinY() || ny >= OpenAir.this.ctx.world().getMaxY()) {
                    continue;
                }
                this.mut.set(nx, ny, nz);
                if (!OpenAir.this.ctx.world().isLoaded(this.mut)) {
                    this.saturated = true;
                    return;
                }
                final long key = BlockPos.asLong(nx, ny, nz);
                if (!this.seen.contains(key) && passable(this.mut)) {
                    this.seen.add(key);
                    this.queue.enqueue(key);
                    if (this.seen.size() >= this.limit) {
                        this.saturated = true;
                        return;
                    }
                }
            }
        }

        public boolean done() {
            return this.done;
        }

        /** Bigger than the limit, or reaching a chunk that is not loaded: {@link #cells} is only part of it. */
        public boolean saturated() {
            return this.saturated;
        }

        public LongOpenHashSet cells() {
            return this.seen;
        }
    }

    /** Starts the flood of the region around {@code (x, y, z)}, to be taken up with {@link Flood#advance}. */
    public Flood beginRegion(int x, int y, int z, int limit) {
        return new Flood(x, y, z, limit);
    }

    /**
     * The connected air around {@code (x, y, z)}, up to the cap, taken up where the last call stopped. Answers
     * {@link #PENDING} while the flood is not done and the deadline has passed; ask again for the same spot.
     */
    public int volumeStep(int x, int y, int z, long deadlineNanos) {
        final long start = BlockPos.asLong(x, y, z);
        if (this.known.containsKey(start)) {
            return this.known.get(start);
        }
        if (this.pending == null) {
            this.floods++;
            this.pending = new Flood(x, y, z, this.cap);
            this.pendingStart = start;
        }
        if (this.pendingStart != start) {
            throw new IllegalStateException("a flood is still running for another spot");
        }
        if (!this.pending.advance(deadlineNanos)) {
            return PENDING;
        }
        final Flood flood = this.pending;
        this.pending = null;
        final int volume = flood.seen.isEmpty() ? 0 : flood.saturated ? this.cap : flood.seen.size();
        if (this.known.size() > MEMO_LIMIT) {
            this.known.clear();
        }
        this.known.put(start, volume);
        for (long cell : flood.seen) {
            this.known.put(cell, volume);
        }
        return volume;
    }

    /** Connected air cells around {@code (x, y, z)}, up to the cap, in one go: for tests and small spots. */
    public int volume(int x, int y, int z) {
        int volume = volumeStep(x, y, z, Long.MAX_VALUE);
        return volume;
    }

    /**
     * How open a floor is locally, whether or not the air around it is connected to anything big: how many of the
     * {@link #LOCAL_SAMPLES} sample cells of a 9x9x9 box centered {@value #LOCAL_CENTER_HEIGHT} above the floor are
     * air. A tunnel reads low, a cavern high. Cells in chunks that are not loaded count as not air.
     */
    public int local(int x, int y, int z) {
        final BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        int air = 0;
        for (int dx = -4; dx <= 4; dx += 2) {
            for (int dy = -4; dy <= 4; dy += 2) {
                for (int dz = -4; dz <= 4; dz += 2) {
                    if (passable(mut.set(x + dx, y + LOCAL_CENTER_HEIGHT + dy, z + dz))) {
                        air++;
                    }
                }
            }
        }
        return air;
    }

    public boolean isOpen(int x, int y, int z) {
        return volume(x, y, z) >= OPEN_CELLS;
    }

    private boolean passable(BlockPos pos) {
        return this.ctx.world().isLoaded(pos) && MovementHelper.fullyPassable(this.ctx, pos);
    }
}
