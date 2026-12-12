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

import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.pathing.movement.MovementHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;

/**
 * The search for a floor to dig out to, spread over as many ticks as it takes. It keeps its progress between calls to
 * {@link #step}: the measure of the air at the feet, the ring it is on, the column in that ring, the floor in that
 * column, the flood a floor is waiting on, the best floor so far, and what {@link OpenAir} has already measured, so it
 * never starts over near the player and no measure holds a tick for longer than the budget it is given. Rings grow
 * outwards from the player; the first floor that qualifies sets a slack of {@link #SLACK} more rings in which a better
 * one may turn up. It only ends NOTHING or UNKNOWN_TERRAIN when the whole loaded radius has been seen.
 * <p>
 * A floor qualifies when it has room to stand and jump in (three blocks of air), keeps clear of lava and of the Nether
 * roof, is not near a target already tried, and is open: when the air the player stands in is a closed region, the
 * floor must lie in a different region of at least {@link OpenAir#OPEN_CELLS} connected cells (we dig towards the
 * outside); when that region is open too (a cave reaching the outside, or unloaded chunks), the floor must be far more
 * open locally ({@link OpenAir#local}) than the spot at the feet, and at least {@link #LOCAL_MIN_PERCENT} percent.
 * The surface and the cave ceiling are searched over the whole useful height, not a band around the feet.
 */
public final class DigOutSearch {

    /** Bound on how far the rings grow: about six chunks, past which a dig-out or a walk through loaded chunks is not realistic. */
    public static final int MAX_RADIUS = 96;
    /** Two orders for the same destination are the same order when they are no farther apart than this many blocks. */
    public static final int SAME_GOAL_BLOCKS = 16;
    /** How many more rings are searched once something qualifies. */
    public static final int SLACK = 8;
    /** The region the player stands in is measured up to this many cells; past it, it counts as open. */
    public static final int OWN_REGION_LIMIT = 30000;
    /** A locally open target is at least this share of its sample box open: a cavern, where a tunnel reads about a third. */
    public static final int LOCAL_MIN_PERCENT = 40;
    /** A locally open target is at least this much more open than the spot at the feet, in percent. */
    public static final int LOCAL_GAIN_PERCENT = 150;
    /** A target is farther than this many blocks when the region at the feet is a closed one. */
    public static final int MIN_DISTANCE = 4;
    /** A target is farther than this many blocks when the comparison is a local one. */
    public static final int LOCAL_MIN_DISTANCE = 8;
    /** Air a target needs over its floor, to stand and jump in. */
    public static final int AIR_OVER_FLOOR = 3;
    /** The Nether roof starts here; nothing at or above it. */
    public static final int NETHER_CEILING = 120;
    /** The lowest floor in the Nether: bedrock is the bottom four layers. */
    public static final int NETHER_FLOOR = 5;

    public enum Status {
        /** The search is not done: the budget ran out, or the radius is not covered yet. It goes on next tick. */
        INCOMPLETE,
        /** A floor was found. */
        FOUND,
        /** Nothing found, and part of what should have been looked at is in chunks that are not loaded: it cannot be judged. */
        UNKNOWN_TERRAIN,
        /** Nothing found, and everything within the radius was loaded and judged. */
        NOTHING
    }

    public record Found(BetterBlockPos floor, int measure, boolean local) {}

    /** The columns the search must skip: a spot launched from a minute ago, or a target already tried. */
    public interface Skip {
        boolean column(int x, int z);
    }

    private final IPlayerContext ctx;
    private final BetterBlockPos origin;
    private final BetterBlockPos goal;
    private final boolean nether;
    private final Skip skip;
    private final Predicate<BlockPos> lavaNear;
    private final OpenAir open;
    private final OpenAir.Flood ownFlood;
    private final double bearingX;
    private final double bearingZ;
    private final int minY;
    private final int maxY;
    private boolean feetMeasured;
    private boolean local;
    private int ownLocal;
    private int neededLocal;
    private int ring;
    private int firstRing;
    private List<int[]> perimeter;
    private int cursor;
    private boolean columnActive;
    private int columnX;
    private int columnZ;
    private int columnY;
    private double columnFlat;
    private double columnToward;
    private int examined;
    private int unloaded;
    private int unloadedAtLimit;
    private int fullyUnloadedRings;
    private Found best;
    private double bestScore = Double.NEGATIVE_INFINITY;
    private int bestRing = Integer.MAX_VALUE;
    private long nanos;
    private long worstTickNanos;
    private Status status = Status.INCOMPLETE;

    public DigOutSearch(IPlayerContext ctx, BetterBlockPos origin, BetterBlockPos goal, boolean nether, Skip skip, Predicate<BlockPos> lavaNear) {
        this.ctx = ctx;
        this.origin = origin;
        this.goal = goal;
        this.nether = nether;
        this.skip = skip;
        this.lavaNear = lavaNear;
        this.open = new OpenAir(ctx);
        this.ownFlood = this.open.beginRegion(origin.x, origin.y, origin.z, OWN_REGION_LIMIT);
        double bx = 0;
        double bz = 0;
        if (goal != null) {
            final double dx = goal.x - origin.x;
            final double dz = goal.z - origin.z;
            final double len = Math.sqrt(dx * dx + dz * dz);
            if (len >= 1) {
                bx = dx / len;
                bz = dz / len;
            }
        }
        this.bearingX = bx;
        this.bearingZ = bz;
        this.minY = Math.max(ctx.world().getMinY() + 1, nether ? NETHER_FLOOR : Integer.MIN_VALUE);
        this.maxY = Math.min(ctx.world().getMaxY() - 2, nether ? NETHER_CEILING - AIR_OVER_FLOOR - 1 : Integer.MAX_VALUE);
    }

    /**
     * Whether the rings have gone past the slack that follows the first qualifying floor. Only once something was
     * found: with nothing found {@code bestRing} is still {@link Integer#MAX_VALUE}, and adding the slack to it would
     * overflow to a negative number and end the search before it looked at a single column.
     */
    public static boolean pastSlack(int ring, boolean found, int bestRing) {
        return found && ring > bestRing + SLACK;
    }

    /** Whether two destinations are the same order: both absent, or no more than {@link #SAME_GOAL_BLOCKS} apart. */
    public static boolean sameGoal(BetterBlockPos a, BetterBlockPos b) {
        if (a == null || b == null) {
            return a == b;
        }
        final double dx = a.x - b.x;
        final double dz = a.z - b.z;
        return dx * dx + dz * dz <= (double) SAME_GOAL_BLOCKS * SAME_GOAL_BLOCKS;
    }

    public BetterBlockPos origin() { return this.origin; }

    public BetterBlockPos goal() { return this.goal; }

    public Status status() { return this.status; }

    public Found best() { return this.best; }

    /** Whether the air at the feet has been measured yet: until then {@link #local} and {@link #ownSize} say nothing. */
    public boolean feetMeasured() { return this.feetMeasured; }

    public boolean local() { return this.local; }

    public int ownSize() { return this.ownFlood.cells().size(); }

    public int ownLocal() { return this.ownLocal; }

    public int neededLocal() { return this.neededLocal; }

    public int ring() { return this.ring; }

    /** The first ring the search looks at: the ring it starts from, once the feet are measured. */
    public int firstRing() { return this.firstRing; }

    public int examined() { return this.examined; }

    public int floods() { return this.open.floods(); }

    /** Time spent in the search so far, in milliseconds. */
    public double millis() { return this.nanos / 1e6; }

    /** The longest a single call to {@link #step} took, in milliseconds: what the budget is checked against. */
    public double worstTickMillis() { return this.worstTickNanos / 1e6; }

    /** Goes on from where it stopped, for about {@code budgetNanos}; the status says whether it is done. */
    public Status step(long budgetNanos) {
        if (this.status != Status.INCOMPLETE) {
            return this.status;
        }
        final long began = System.nanoTime();
        final long deadline = began + budgetNanos;
        if (!this.feetMeasured && !this.measureFeet(deadline)) {
            this.endStep(began);
            return this.status;
        }
        final BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
        while (System.nanoTime() < deadline) {
            if (this.columnActive) {
                if (!this.evaluateColumn(mut, deadline)) {
                    break;
                }
                continue;
            }
            if (this.perimeter == null) {
                if (this.ring > MAX_RADIUS || pastSlack(this.ring, this.best != null, this.bestRing) || this.fullyUnloadedRings >= 2) {
                    this.status = this.best != null ? Status.FOUND : this.unloaded > 0 ? Status.UNKNOWN_TERRAIN : Status.NOTHING;
                    break;
                }
                this.perimeter = perimeter(this.ring);
                this.cursor = 0;
                this.unloadedAtLimit = 0;
            }
            if (this.cursor >= this.perimeter.size()) {
                this.fullyUnloadedRings = this.unloadedAtLimit == this.perimeter.size() ? this.fullyUnloadedRings + 1 : 0;
                this.perimeter = null;
                this.ring++;
                continue;
            }
            final int[] column = this.perimeter.get(this.cursor++);
            this.beginColumn(this.origin.x + column[0], this.origin.z + column[1], mut);
        }
        this.endStep(began);
        return this.status;
    }

    private void endStep(long began) {
        final long spent = System.nanoTime() - began;
        this.nanos += spent;
        this.worstTickNanos = Math.max(this.worstTickNanos, spent);
    }

    private boolean measureFeet(long deadline) {
        if (!this.ownFlood.advance(deadline)) {
            return false;
        }
        this.local = this.ownFlood.saturated();
        this.ownLocal = this.open.local(this.origin.x, this.origin.y, this.origin.z);
        this.neededLocal = Math.min(OpenAir.LOCAL_SAMPLES, Math.max(OpenAir.LOCAL_SAMPLES * LOCAL_MIN_PERCENT / 100, this.ownLocal * LOCAL_GAIN_PERCENT / 100));
        this.ring = (this.local ? LOCAL_MIN_DISTANCE : MIN_DISTANCE) + 1;
        this.firstRing = this.ring;
        this.feetMeasured = true;
        return true;
    }

    private static List<int[]> perimeter(int r) {
        final List<int[]> cells = new ArrayList<>(8 * r);
        for (int i = -r; i <= r; i++) {
            cells.add(new int[]{i, -r});
            cells.add(new int[]{i, r});
        }
        for (int i = -r + 1; i <= r - 1; i++) {
            cells.add(new int[]{-r, i});
            cells.add(new int[]{r, i});
        }
        return cells;
    }

    private void beginColumn(int x, int z, BlockPos.MutableBlockPos mut) {
        if (!this.ctx.world().isLoaded(mut.set(x, this.origin.y, z))) {
            this.unloaded++;
            this.unloadedAtLimit++;
            return;
        }
        if (this.skip.column(x, z)) {
            return;
        }
        this.examined++;
        final int dx = x - this.origin.x;
        final int dz = z - this.origin.z;
        this.columnFlat = Math.sqrt(dx * dx + dz * dz);
        this.columnToward = (dx * this.bearingX + dz * this.bearingZ) / this.columnFlat;
        this.columnX = x;
        this.columnZ = z;
        this.columnY = this.maxY;
        this.columnActive = true;
    }

    /** Goes down the active column from where it stopped; false when it stopped for the deadline, with the spot to take up kept. */
    private boolean evaluateColumn(BlockPos.MutableBlockPos mut, long deadline) {
        final int x = this.columnX;
        final int z = this.columnZ;
        for (int y = this.columnY; y >= this.minY; y--) {
            if (!MovementHelper.fullyPassable(this.ctx, mut.set(x, y, z))
                    || !MovementHelper.fullyPassable(this.ctx, mut.set(x, y + 1, z))
                    || !MovementHelper.fullyPassable(this.ctx, mut.set(x, y + 2, z))
                    || MovementHelper.fullyPassable(this.ctx, mut.set(x, y - 1, z))
                    || (!this.local && this.ownFlood.cells().contains(BlockPos.asLong(x, y, z)))) {
                continue;
            }
            final int measure = this.local ? this.open.local(x, y, z) : this.open.volumeStep(x, y, z, deadline);
            if (measure == OpenAir.PENDING) {
                this.columnY = y;
                return false;
            }
            this.consider(x, y, z, measure);
            if (System.nanoTime() >= deadline) {
                this.columnY = y - 1;
                return false;
            }
        }
        this.columnActive = false;
        return true;
    }

    private void consider(int x, int y, int z, int measure) {
        if (measure < (this.local ? this.neededLocal : OpenAir.OPEN_CELLS)) {
            return;
        }
        final int dy = y - this.origin.y;
        final double score = (this.local ? measure * 20.0 : measure) * 1000.0 + this.columnToward * 100
                - Math.sqrt(this.columnFlat * this.columnFlat + 9.0 * dy * dy);
        if (score <= this.bestScore) {
            return;
        }
        final BetterBlockPos floor = new BetterBlockPos(x, y, z);
        if (this.lavaNear.test(floor)) {
            return;
        }
        this.best = new Found(floor, measure, this.local);
        this.bestScore = score;
        this.bestRing = Math.min(this.bestRing, this.ring);
    }
}
