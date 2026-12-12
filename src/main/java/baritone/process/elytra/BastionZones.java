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
import baritone.api.utils.BetterBlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class BastionZones {
    private final Set<Integer> inside = new HashSet<>();
    private volatile List<BastionZone> zones = List.of();
    private int nextId = 1;
    private int lastRefusedMerges;

    List<BastionZone> current() {
        return this.zones;
    }

    void rebuild(List<BastionZone> pieces, Player player, List<BetterBlockPos> path, double detectMs) {
        final Settings settings = Baritone.settings();
        final int margin = settings.elytraBastionZoneMargin.value;
        final int maxSize = settings.elytraBastionMaxZoneSize.value;
        final BastionZoneMerger.Result result = BastionZoneMerger.merge(pieces, settings.elytraBastionMergeDistance.value, maxSize);
        if (result.refused() != this.lastRefusedMerges && result.refused() > 0) {
            BastionZoneReport.mergeBounded(result.refused(), maxSize);
        }
        this.lastRefusedMerges = result.refused();
        final List<BastionZone> previous = this.zones;
        final List<BastionZone> rebuilt = new ArrayList<>();
        final Set<Integer> claimed = new HashSet<>();
        for (BastionZone merged : result.zones()) {
            if (!BastionSignature.recognises(merged)) {
                continue;
            }
            final List<BastionZone> olds = new ArrayList<>();
            for (BastionZone old : previous) {
                if (!claimed.contains(old.id()) && old.intersects(merged)) {
                    olds.add(old);
                }
            }
            final BastionZone before = olds.stream().min(Comparator.comparingInt(BastionZone::id)).orElse(null);
            final BastionZone zone = before == null
                    ? merged.withId(this.nextId++, System.currentTimeMillis())
                    : merged.withId(before.id(), before.detectedAtMs());
            for (BastionZone old : olds) {
                claimed.add(old.id());
                if (old.id() != zone.id()) {
                    BastionZoneReport.merged(old.id(), zone.id());
                }
            }
            rebuilt.add(zone);
            if (before == null) {
                BastionZoneReport.detected("created", zone, margin, player, path, detectMs);
            } else if (zone.volume() > before.volume() || zone.blocks() > before.blocks()) {
                BastionZoneReport.detected("grown", zone, margin, player, path, detectMs);
            }
        }
        for (BastionZone old : previous) {
            if (!claimed.contains(old.id())) {
                BastionZoneReport.forgotten(old.id());
            }
        }
        this.zones = List.copyOf(rebuilt);
    }

    void track(Player player) {
        final int margin = Baritone.settings().elytraBastionZoneMargin.value;
        final Vec3 position = player.position();
        final Set<Integer> now = new HashSet<>();
        for (BastionZone zone : this.zones) {
            if (zone.box(margin).contains(position)) {
                now.add(zone.id());
                if (!this.inside.contains(zone.id())) {
                    BastionZoneReport.crossing("entered", zone, margin, player);
                }
            }
        }
        for (BastionZone zone : this.zones) {
            if (this.inside.contains(zone.id()) && !now.contains(zone.id())) {
                BastionZoneReport.crossing("left", zone, margin, player);
            }
        }
        this.inside.clear();
        this.inside.addAll(now);
    }

    void clear(String reason) {
        if (!this.zones.isEmpty()) {
            BastionZoneReport.cleared(this.zones.size(), reason);
        }
        this.zones = List.of();
        this.inside.clear();
        this.lastRefusedMerges = 0;
    }
}
