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

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

final class BastionChunkScan {
    private static final Predicate<BlockState> IS_BASTION = state -> BastionSignature.isCandidate(state.getBlock());

    private final LevelChunk chunk;
    private final List<BastionBlock> found = new ArrayList<>();
    private int nextSection;
    private long elapsedNanos;

    BastionChunkScan(LevelChunk chunk) {
        this.chunk = chunk;
    }

    long key() {
        return this.chunk.getPos().toLong();
    }

    List<BastionBlock> found() {
        return this.found;
    }

    double elapsedMs() {
        return this.elapsedNanos / 1.0e6;
    }

    boolean step(long deadlineNanos) {
        final long start = System.nanoTime();
        final LevelChunkSection[] sections = this.chunk.getSections();
        do {
            if (this.nextSection >= sections.length) {
                break;
            }
            this.scanSection(sections[this.nextSection], this.nextSection);
            this.nextSection++;
        } while (System.nanoTime() < deadlineNanos);
        this.elapsedNanos += System.nanoTime() - start;
        return this.nextSection >= sections.length;
    }

    private void scanSection(LevelChunkSection section, int index) {
        if (section == null || section.hasOnlyAir() || !section.maybeHas(IS_BASTION)) {
            return;
        }
        final int baseX = this.chunk.getPos().getMinBlockX();
        final int baseZ = this.chunk.getPos().getMinBlockZ();
        final int baseY = (this.chunk.getMinSectionY() + index) << 4;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    final BlockState state = section.getBlockState(x, y, z);
                    if (IS_BASTION.test(state)) {
                        this.found.add(new BastionBlock(baseX + x, baseY + y, baseZ + z, state.getBlock()));
                    }
                }
            }
        }
    }
}
