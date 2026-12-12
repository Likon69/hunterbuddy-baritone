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
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

public final class LavaStall {

    private Vec3 anchor;
    private int anchorTick;

    public boolean stuck(final LocalPlayer player) {
        final int window = Baritone.settings().elytraLavaStallTicks.value;
        if (window <= 0 || !player.isInLava() || !player.isFallFlying()) {
            this.anchor = null;
            return false;
        }
        final int now = player.tickCount;
        final Vec3 pos = player.position();
        if (this.anchor == null || now < this.anchorTick) {
            this.anchor = pos;
            this.anchorTick = now;
            return false;
        }
        if (now - this.anchorTick < window) {
            return false;
        }
        final boolean stuck = pos.distanceTo(this.anchor) < Baritone.settings().elytraLavaStallBlocks.value;
        this.anchor = pos;
        this.anchorTick = now;
        return stuck;
    }

    public void reset() {
        this.anchor = null;
    }
}
