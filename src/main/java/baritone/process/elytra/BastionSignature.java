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

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.Set;

final class BastionSignature {
    static final int LARGEST_RUINED_PORTAL_BLOCKS = 145;

    static final Set<Block> OWN_BLOCKS = Set.of(
            Blocks.GILDED_BLACKSTONE, Blocks.BLACKSTONE_STAIRS, Blocks.BLACKSTONE_SLAB, Blocks.BLACKSTONE_WALL);

    static final Set<Block> SHARED_BLOCKS = Set.of(
            Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS,
            Blocks.CHISELED_POLISHED_BLACKSTONE, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS,
            Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_WALL, Blocks.IRON_CHAIN);

    private BastionSignature() {
    }

    static boolean isCandidate(Block block) {
        return OWN_BLOCKS.contains(block) || SHARED_BLOCKS.contains(block);
    }

    static int ownBlocks(BastionZone zone) {
        int total = 0;
        for (var entry : zone.materials().entrySet()) {
            if (OWN_BLOCKS.contains(entry.getKey())) {
                total += entry.getValue();
            }
        }
        return total;
    }

    static boolean recognises(BastionZone zone) {
        return ownBlocks(zone) > 0 || zone.blocks() > LARGEST_RUINED_PORTAL_BLOCKS;
    }
}
