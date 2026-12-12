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
import baritone.api.Settings;
import baritone.api.event.events.ChunkEvent;
import baritone.api.event.events.RenderEvent;
import baritone.api.event.events.TickEvent;
import baritone.api.event.events.WorldEvent;
import baritone.api.event.events.type.EventState;
import baritone.api.event.listener.AbstractGameEventListener;
import baritone.api.utils.BetterBlockPos;
import baritone.api.utils.Helper;
import baritone.api.utils.IPlayerContext;
import baritone.utils.IRenderer;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.awt.Color;
import java.util.List;
import java.util.function.Supplier;

public final class BastionAvoidance implements AbstractGameEventListener, Helper {
    private static final Color BOX_COLOR = new Color(0xFF8C00);
    private static final int CULL_CHECK_TICKS = 200;

    private final IPlayerContext ctx;
    private final Supplier<List<BetterBlockPos>> path;
    private final BastionMemory memory = new BastionMemory();
    private final BastionScanQueue queue = new BastionScanQueue();
    private final BastionZones zones = new BastionZones();
    private final BastionScanStats stats = new BastionScanStats();
    private boolean active;
    private boolean dirty;
    private boolean failureShown;
    private double dirtyDetectMs;
    private int ticks;

    public BastionAvoidance(IPlayerContext ctx, Supplier<List<BetterBlockPos>> path) {
        this.ctx = ctx;
        this.path = path;
    }

    List<BastionZone> zones() {
        return this.zones.current();
    }

    @Override
    public void onChunkEvent(ChunkEvent event) {
        if (Baritone.settings().elytraBastionAvoidance.value && event.isPostPopulate() && this.inNether()) {
            this.queue.enqueue(ChunkPos.asLong(event.getX(), event.getZ()));
        }
    }

    @Override
    public void onTick(TickEvent event) {
        if (event.getType() != TickEvent.Type.IN) {
            return;
        }
        try {
            this.tick();
        } catch (RuntimeException e) {
            this.fail("tick", e);
        }
    }

    @Override
    public void onRenderPass(RenderEvent event) {
        try {
            this.render(event);
        } catch (RuntimeException e) {
            this.fail("render", e);
        }
    }

    @Override
    public void onWorldEvent(WorldEvent event) {
        if (event.getState() == EventState.POST) {
            this.reset(event.getWorld() == null ? "world unloaded" : "world or dimension changed");
        }
    }

    private boolean inNether() {
        return this.ctx.world() != null && this.ctx.world().dimension() == Level.NETHER;
    }

    private void tick() {
        final Settings settings = Baritone.settings();
        if (!settings.elytraBastionAvoidance.value) {
            if (this.active) {
                this.reset("setting turned off");
            }
            return;
        }
        final Player player = this.ctx.player();
        if (player == null || this.ctx.world() == null) {
            return;
        }
        if (!this.inNether()) {
            if (this.active) {
                this.reset("not in the nether");
            }
            return;
        }
        this.active = true;
        if (!this.queue.started()) {
            this.queue.startSweep(player.chunkPosition(), this.ctx.minecraft().options.renderDistance().get() + 1);
        }
        this.queue.run(this.ctx, this.memory, this::analysed);
        if (++this.ticks % CULL_CHECK_TICKS == 0
                && this.memory.forgetBeyond(player.chunkPosition(), settings.elytraCacheCullDistance.value / 16)) {
            this.markDirty(0.0);
        }
        if (this.dirty) {
            this.rebuild(player);
        }
        this.zones.track(player);
    }

    private void render(RenderEvent event) {
        final Settings settings = Baritone.settings();
        final List<BastionZone> current = this.zones.current();
        if (!settings.elytraBastionAvoidance.value || !settings.elytraRenderBastionZones.value || current.isEmpty() || !this.inNether()) {
            return;
        }
        final int margin = settings.elytraBastionZoneMargin.value;
        final BufferBuilder builder = IRenderer.startLines(BOX_COLOR);
        for (BastionZone zone : current) {
            IRenderer.emitAABB(builder, event.getModelViewStack(), zone.box(margin), settings.pathRenderLineWidthPixels.value);
        }
        IRenderer.endLines(builder, settings.renderPathIgnoreDepth.value);
    }

    private void analysed(BastionChunkScan scan) {
        final Settings settings = Baritone.settings();
        final List<BastionZone> pieces = scan.found().isEmpty() ? null
                : BastionZoneMerger.cluster(scan.found(), settings.elytraBastionMergeDistance.value,
                        settings.elytraBastionMaxZoneSize.value);
        if (this.memory.record(scan.key(), pieces)) {
            this.markDirty(scan.elapsedMs());
        }
        this.stats.recordScan(scan.elapsedMs());
    }

    private void rebuild(Player player) {
        final long start = System.nanoTime();
        this.dirty = false;
        this.zones.rebuild(this.memory.pieces(), player, this.path.get(), this.dirtyDetectMs);
        this.dirtyDetectMs = 0.0;
        this.stats.recordRebuild((System.nanoTime() - start) / 1.0e6);
    }

    private void markDirty(double detectMs) {
        this.dirty = true;
        this.dirtyDetectMs = Math.max(this.dirtyDetectMs, detectMs);
    }

    private void fail(String where, RuntimeException e) {
        BastionLogThrottle.log("fail" + where, "bastion " + where + " failed: " + e);
        if (!this.failureShown) {
            this.failureShown = true;
            logDirect("Bastion zones failed in " + where + ": " + e + " (shown once, see the flight log)");
        }
    }

    private void reset(String reason) {
        this.zones.clear(reason);
        this.memory.clear();
        this.queue.reset();
        this.active = false;
        this.dirty = false;
        this.dirtyDetectMs = 0.0;
        this.ticks = 0;
    }
}
