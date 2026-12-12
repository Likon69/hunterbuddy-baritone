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

import baritone.Baritone;
import baritone.api.event.events.BlockChangeEvent;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.IPlayerContext;
import baritone.process.ElytraProcess;
import dev.babbaj.pathfinder.PathSegment;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

public final class BastionRouting {
    private static final double PATH_REACH = 16.0;

    private enum Proximity { INSIDE("player or destination is inside it, not an obstacle"), MARGIN("player or destination is in its margin, margin 0 only"),
        OUTSIDE("player and destination are outside it, current margin");
        private final String text;

        Proximity(String text) {
            this.text = text;
        }
    }

    private enum Kind { NO_MARGIN, TOLERATED, UNRELATED }

    private record Detour(Kind kind, BlockPos dst, double span, Set<Integer> ids) {
        boolean holdsFor(Vec3 position) {
            return position.distanceTo(Vec3.atCenterOf(this.dst)) <= this.span + PATH_REACH;
        }
    }

    private final IPlayerContext ctx;
    private final ElytraProcess process;
    private final Supplier<BastionWriter> create;
    private final boolean shared;
    private final Vec3 destination;
    private volatile BastionWriter writer;
    private volatile boolean closed;
    private volatile Detour detour;
    private List<BastionVolume> seen = List.of();
    private Map<Integer, Proximity> proximity = Map.of();
    private Map<Integer, Proximity> shown = Map.of();
    private final Map<Integer, Integer> requested = new HashMap<>();

    BastionRouting(IPlayerContext ctx, ElytraProcess process, Vec3 destination, BastionWriter writer,
                   Supplier<BastionWriter> create, boolean shared) {
        this.ctx = ctx;
        this.process = process;
        this.destination = destination;
        this.writer = writer;
        this.create = create;
        this.shared = shared;
    }

    static BastionRouting inert(IPlayerContext ctx, ElytraProcess process, Vec3 destination) {
        return new BastionRouting(ctx, process, destination, null, null, false);
    }

    static BastionRouting fenced(IPlayerContext ctx, ElytraProcess process, Vec3 destination,
                                 NetherPathfinderContext corridor, Consumer<LevelChunk> repack) {
        return new BastionRouting(ctx, process, destination, new BastionWriter(ctx, corridor, repack), null, false);
    }

    static BastionRouting shared(IPlayerContext ctx, ElytraProcess process, Vec3 destination, NetherPathfinderContext npf) {
        final BastionMirror existing = process.bastionMirror(npf, false);
        if (existing != null) {
            existing.claim();
        }
        return new BastionRouting(ctx, process, destination, existing == null ? null : existing.writer(),
                () -> process.bastionMirror(npf, true).writer(), true);
    }

    NetherPathfinderContext context() {
        return this.writer.context();
    }

    public void close() {
        this.closed = true;
    }

    boolean alive() {
        return !this.closed;
    }

    private List<BastionVolume> applied() {
        final BastionWriter held = this.writer;
        return held == null ? List.of() : held.applied();
    }

    BastionSearch begin(BlockPos src, BlockPos dst, boolean fenced, BiPredicate<BlockPos, PathSegment> stub,
                        Function<Throwable, Throwable> unwrap) {
        return this.safely("begin", () -> {
            if (this.closed || this.writer == null && this.create == null || !this.shared && !fenced) {
                return null;
            }
            if (this.ctx.minecraft().isSameThread()) {
                final Detour held = this.detour;
                if (held != null && !held.dst().equals(dst)) {
                    this.release();
                }
                this.tick();
            }
            return this.applied().isEmpty() ? null : new BastionSearch(this, src, dst, stub, unwrap);
        }, null);
    }

    void feed(LevelChunk chunk) {
        if (this.shared) {
            this.process.mirrorChunk(chunk);
        }
    }

    void blockChanged(BlockChangeEvent event) {
        if (this.shared) {
            this.process.mirrorBlocks(event);
        }
    }

    void culled(int chunkX, int chunkZ, int distance) {
        if (this.shared) {
            this.process.mirrorCull(chunkX, chunkZ, distance);
        }
    }

    void tick() {
        this.safely("tick", () -> {
            if (this.closed || this.writer == null && this.create == null) {
                return null;
            }
            final List<BastionZone> zones = this.process.bastions().zones();
            if (this.writer == null) {
                if (zones.isEmpty()) {
                    return null;
                }
                this.writer = this.create.get();
            }
            if (!zones.isEmpty() || !this.applied().isEmpty() || !this.seen.isEmpty()) {
                this.sync(zones);
            }
            return null;
        }, null);
    }

    boolean blocks(Vec3 from, Vec3 to, int tick, int delay) {
        return this.safely("blocks", () -> {
            for (BastionVolume volume : this.applied()) {
                final Integer last = this.requested.get(volume.id());
                if (volume.blocksSegment(from, to) && (last == null || tick - last >= delay)) {
                    this.requested.put(volume.id(), tick);
                    BastionRouteReport.pathInvalidated(volume.id());
                    return true;
                }
            }
            return false;
        }, false);
    }

    boolean entersZone(AABB swept, Vec3 start) {
        try {
            for (BastionVolume volume : this.applied()) {
                if (volume.blocksMotion(swept, start)) {
                    return true;
                }
            }
        } catch (RuntimeException e) {
            BastionLogThrottle.log("guardentersZone", "bastion entersZone failed: " + e);
        }
        return false;
    }

    private <T> T safely(String what, Supplier<T> body, T fallback) {
        try {
            return body.get();
        } catch (RuntimeException e) {
            BastionLogThrottle.log("guard" + what, "bastion " + what + " failed: " + e);
            return fallback;
        }
    }

    <T> CompletableFuture<T> afterWrites(Supplier<CompletableFuture<T>> search) {
        return this.applied().isEmpty() ? search.get() : this.writer.whenWritten().thenCompose(written -> search.get());
    }

    CompletableFuture<Void> marginZero(BlockPos dst) {
        if (this.closed || this.applied().isEmpty() || this.detour != null) {
            return null;
        }
        final CompletableFuture<Void> done = new CompletableFuture<>();
        this.ctx.minecraft().execute(() -> {
            try {
                if (this.detour == null) {
                    this.detour = this.detourFor(Kind.NO_MARGIN, dst, Set.of());
                    BastionRouteReport.noMargin();
                    this.sync(this.process.bastions().zones());
                }
            } catch (RuntimeException e) {
                BastionLogThrottle.log("marginZeroFailed", "bastion margin drop failed: " + e);
            } finally {
                this.writer.whenWritten().thenRunAsync(() -> done.complete(null), this.ctx.minecraft()::execute);
            }
        });
        return done;
    }

    CompletableFuture<PathSegment> judge(BlockPos dst, CompletableFuture<PathSegment> real, BlockPos src,
                                         BiPredicate<BlockPos, PathSegment> stub) {
        return real.whenComplete((segment, ex) -> this.ctx.minecraft().execute(() -> {
            try {
                final Set<Integer> crossed = ex == null && !stub.test(src, segment) ? this.crossedBy(segment) : Set.of();
                this.release();
                this.detour = this.detourFor(crossed.isEmpty() ? Kind.UNRELATED : Kind.TOLERATED, dst, crossed);
                if (!crossed.isEmpty()) {
                    BastionRouteReport.throughZones(crossed);
                }
                this.sync(this.process.bastions().zones());
            } catch (RuntimeException e) {
                BastionLogThrottle.log("judgeFailed", "bastion judging failed: " + e);
            }
        }));
    }

    private Detour detourFor(Kind kind, BlockPos dst, Set<Integer> ids) {
        return new Detour(kind, dst, this.ctx.player().position().distanceTo(Vec3.atCenterOf(dst)), ids);
    }

    private Set<Integer> crossedBy(PathSegment segment) {
        final Set<Integer> crossed = new HashSet<>();
        Vec3 previous = null;
        for (long packed : segment.packed) {
            final BetterBlockPos node = BetterBlockPos.deserializeFromLong(packed);
            final Vec3 point = new Vec3(node.x + 0.5, node.y + 0.5, node.z + 0.5);
            if (previous != null) {
                for (BastionVolume volume : this.seen) {
                    if (volume.touchesSegment(previous, point)) {
                        crossed.add(volume.id());
                    }
                }
            }
            previous = point;
        }
        return crossed;
    }

    private void release() {
        final Detour held = this.detour;
        if (held != null) {
            this.detour = null;
            if (held.kind() != Kind.UNRELATED) {
                BastionRouteReport.released(held.kind() == Kind.NO_MARGIN ? "margin 0 for this path" : "zone tolerance");
            }
        }
    }

    private void sync(List<BastionZone> zones) {
        if (this.closed || this.ctx.player() == null || this.ctx.world() == null) {
            return;
        }
        final int margin = Baritone.settings().elytraBastionZoneMargin.value;
        final Vec3 position = this.ctx.player().position();
        final List<BastionVolume> geometry = volumes(zones, margin);
        if (!geometry.equals(this.seen)) {
            this.seen = geometry;
            this.requested.clear();
            this.release();
        }
        if (this.detour != null && !this.detour.holdsFor(position)) {
            this.release();
        }
        final Detour held = this.detour;
        final List<BastionVolume> next = new ArrayList<>(zones.size());
        final Map<Integer, Proximity> states = new HashMap<>();
        final Map<Integer, Proximity> shownNow = new HashMap<>();
        for (BastionZone zone : zones) {
            final Proximity before = this.proximity.getOrDefault(zone.id(), Proximity.OUTSIDE);
            final Proximity player = this.proximityOf(zone, before, margin, position);
            final Proximity goal = instant(zone, margin, this.destination);
            final Proximity state = player.ordinal() <= goal.ordinal() ? player : goal;
            states.put(zone.id(), player);
            if (state != this.shown.getOrDefault(zone.id(), Proximity.OUTSIDE)) {
                BastionRouteReport.proximity(zone.id(), state.text);
            }
            shownNow.put(zone.id(), state);
            final BastionVolume volume = this.volumeFor(zone, state, margin, held);
            if (volume != null) {
                next.add(volume);
            }
        }
        this.proximity = states;
        this.shown = shownNow;
        if (!next.equals(this.applied())) {
            this.writer.write(next);
        }
    }

    private Proximity proximityOf(BastionZone zone, Proximity before, int margin, Vec3 position) {
        final AABB real = zone.box(0);
        final AABB reach = zone.box(margin);
        final Proximity now = instant(zone, margin, position);
        if (now.ordinal() < before.ordinal()) {
            return now;
        }
        final double clear = Math.max(margin, Baritone.settings().elytraPathNodeSize.value);
        Proximity state = before;
        if (state == Proximity.INSIDE && !real.inflate(clear).contains(position)) {
            state = Proximity.MARGIN;
        }
        if (state == Proximity.MARGIN && !reach.inflate(clear).contains(position)) {
            state = Proximity.OUTSIDE;
        }
        return state;
    }

    private static Proximity instant(BastionZone zone, int margin, Vec3 point) {
        return zone.box(0).contains(point) ? Proximity.INSIDE : zone.box(margin).contains(point) ? Proximity.MARGIN : Proximity.OUTSIDE;
    }

    private BastionVolume volumeFor(BastionZone zone, Proximity state, int margin, Detour held) {
        if (state == Proximity.INSIDE || held != null && held.kind() == Kind.TOLERATED && held.ids().contains(zone.id())) {
            return null;
        }
        final boolean bare = state == Proximity.MARGIN || held != null && held.kind() == Kind.NO_MARGIN;
        return BastionVolume.of(zone, bare ? 0 : margin);
    }

    private static List<BastionVolume> volumes(List<BastionZone> zones, int margin) {
        final List<BastionVolume> volumes = new ArrayList<>(zones.size());
        for (BastionZone zone : zones) {
            volumes.add(BastionVolume.of(zone, margin));
        }
        return volumes;
    }
}
