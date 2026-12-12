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

import net.minecraft.core.BlockPos;
import dev.babbaj.pathfinder.PathSegment;

import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Supplier;

final class BastionSearch {
    private final BastionRouting routing;
    private final BlockPos src;
    private final BlockPos dst;
    private final BiPredicate<BlockPos, PathSegment> stub;
    private final Function<Throwable, Throwable> unwrap;

    BastionSearch(BastionRouting routing, BlockPos src, BlockPos dst, BiPredicate<BlockPos, PathSegment> stub,
                  Function<Throwable, Throwable> unwrap) {
        this.routing = routing;
        this.src = src;
        this.dst = dst;
        this.stub = stub;
        this.unwrap = unwrap;
    }

    CompletableFuture<PathSegment> run(Supplier<CompletableFuture<PathSegment>> zoned,
                                       Supplier<CompletableFuture<PathSegment>> fullMap,
                                       Supplier<CompletableFuture<PathSegment>> plain) {
        try {
            return this.otherwise(this.routing.afterWrites(zoned), () -> {
                final CompletableFuture<Void> bare = this.routing.marginZero(this.dst);
                if (bare == null) {
                    return this.realMap(fullMap);
                }
                return bare.thenCompose(written -> this.otherwise(zoned.get(), () -> this.realMap(fullMap)));
            }).exceptionallyCompose(ex -> this.withoutZones(ex, plain));
        } catch (RuntimeException e) {
            return this.withoutZones(e, plain);
        }
    }

    private CompletableFuture<PathSegment> withoutZones(Throwable failure, Supplier<CompletableFuture<PathSegment>> plain) {
        final Throwable cause = this.unwrap.apply(failure);
        if (cause instanceof PathCalculationException) {
            return CompletableFuture.failedFuture(cause);
        }
        BastionLogThrottle.log("searchFailed", "bastion search failed, searching without zones: " + cause);
        return plain.get();
    }

    private CompletableFuture<PathSegment> realMap(Supplier<CompletableFuture<PathSegment>> fullMap) {
        return this.routing.judge(this.dst, fullMap.get(), this.src, this.stub);
    }

    private CompletableFuture<PathSegment> otherwise(CompletableFuture<PathSegment> attempt,
                                                     Supplier<CompletableFuture<PathSegment>> next) {
        return attempt.handle((segment, ex) -> {
            if (ex == null && !this.stub.test(this.src, segment)) {
                return CompletableFuture.completedFuture(segment);
            }
            final Throwable cause = ex == null ? null : this.unwrap.apply(ex);
            if (cause != null && !(cause instanceof PathCalculationException)) {
                return CompletableFuture.<PathSegment>failedFuture(cause);
            }
            return this.routing.alive() ? next.get() : CompletableFuture.<PathSegment>failedFuture(cause == null
                    ? new PathCalculationException("Search owner is gone") : cause);
        }).thenCompose(Function.identity());
    }
}
