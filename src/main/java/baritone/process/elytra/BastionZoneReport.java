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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

final class BastionZoneReport {
    private BastionZoneReport() {}

    static void detected(String event, BastionZone zone, int margin, Player player, List<BetterBlockPos> path,
                         double detectMs) {
        if (!FlightLog.enabled()) {
            return;
        }
        final AABB box = zone.box(margin);
        final Vec3 pos = player.position();
        final Vec3 velocity = player.getDeltaMovement();
        final double speed = velocity.length() * 20.0;
        final Vec3 toBox = new Vec3(toward(pos.x, box.minX, box.maxX), toward(pos.y, box.minY, box.maxY),
                toward(pos.z, box.minZ, box.maxZ));
        final double horizontal = Math.hypot(toBox.x, toBox.z);
        final double vertical = Math.abs(toBox.y);
        final double distance = toBox.length();
        final double closing = distance == 0.0 ? 0.0 : velocity.dot(toBox) / distance * 20.0;
        final String eta = distance == 0.0 ? "inside" : closing < 0.1 ? "not closing"
                : String.format(Locale.ROOT, "%.1fs", distance / closing);
        BastionLogThrottle.log("detected" + zone.id() + event, String.format(Locale.ROOT,
                "bastion zone #%d %s: size %dx%dx%d, %d blocks (%d own) %s, margin %d, player gap horizontal %.1f vertical %.1f, "
                        + "speed %.1f b/s, reach in %s, path %s, detection %.2f ms",
                zone.id(), event, zone.sizeX(), zone.sizeY(), zone.sizeZ(), zone.blocks(), BastionSignature.ownBlocks(zone), materials(zone), margin,
                horizontal, vertical, speed, eta, pathCut(path, pos, box), detectMs));
    }

    static void crossing(String event, BastionZone zone, int margin, Player player) {
        if (!FlightLog.enabled()) {
            return;
        }
        BastionLogThrottle.log("crossing" + zone.id() + event, String.format(Locale.ROOT,
                "bastion zone #%d: player %s, size %dx%dx%d, margin %d, speed %.1f b/s",
                zone.id(), event, zone.sizeX(), zone.sizeY(), zone.sizeZ(), margin,
                player.getDeltaMovement().length() * 20.0));
    }

    static void cleared(int zones, String reason) {
        if (!FlightLog.enabled()) {
            return;
        }
        BastionLogThrottle.log("cleared", "bastion zones cleared: " + zones + " zones, " + reason);
    }

    static void mergeBounded(int refused, int maxSize) {
        if (!FlightLog.enabled()) {
            return;
        }
        BastionLogThrottle.log("mergeBounded", "bastion merge bounded: " + refused + " merges refused, zone size limit " + maxSize
                + " blocks per axis (provisional)");
    }

    static void forgotten(int id) {
        BastionLogThrottle.log("forgotten" + id, "bastion zone #" + id + " forgotten: out of range");
    }

    static void merged(int id, int into) {
        BastionLogThrottle.log("merged" + id, "bastion zone #" + id + " merged into #" + into);
    }

    static void scanStats(int chunks, double averageMs, double maxMs, int rebuilds, double rebuildAverageMs,
                          double rebuildMaxMs) {
        if (!FlightLog.enabled()) {
            return;
        }
        BastionLogThrottle.log("scanStats", String.format(Locale.ROOT,
                "bastion scan: %d chunks, average %.3f ms, worst %.3f ms; %d rebuilds, average %.3f ms, worst %.3f ms",
                chunks, averageMs, maxMs, rebuilds, rebuildAverageMs, rebuildMaxMs));
    }

    private static String materials(BastionZone zone) {
        final Map<String, Integer> byName = new TreeMap<>();
        for (Map.Entry<Block, Integer> entry : zone.materials().entrySet()) {
            byName.put(BuiltInRegistries.BLOCK.getKey(entry.getKey()).getPath(), entry.getValue());
        }
        return byName.toString();
    }

    private static int nearestNode(List<BetterBlockPos> path, Vec3 pos) {
        int nearest = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < path.size(); i++) {
            final BetterBlockPos node = path.get(i);
            final double dist = pos.distanceToSqr(node.x + 0.5, node.y + 0.5, node.z + 0.5);
            if (dist < best) {
                best = dist;
                nearest = i;
            }
        }
        return nearest;
    }

    private static String pathCut(List<BetterBlockPos> path, Vec3 pos, AABB box) {
        if (path == null || path.isEmpty()) {
            return "none";
        }
        int nodes = 0;
        int segments = 0;
        Vec3 previous = null;
        for (int i = nearestNode(path, pos); i < path.size(); i++) {
            final BetterBlockPos node = path.get(i);
            final Vec3 point = new Vec3(node.x + 0.5, node.y + 0.5, node.z + 0.5);
            if (box.contains(point)) {
                nodes++;
            }
            if (previous != null && (box.contains(previous) || box.clip(previous, point).isPresent())) {
                segments++;
            }
            previous = point;
        }
        return (nodes + segments > 0 ? "cut" : "clear") + " (nodes " + nodes + ", segments " + segments + ")";
    }

    private static double toward(double value, double min, double max) {
        return value < min ? min - value : value > max ? max - value : 0.0;
    }
}
