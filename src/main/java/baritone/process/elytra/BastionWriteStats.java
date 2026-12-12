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

final class BastionWriteStats {
    private static final int REPORT_EVERY_WRITES = 200;

    private int writes;
    private long calls;
    private double totalMs;
    private double worstMs;

    void record(int setBlockCalls, double ms) {
        this.calls += setBlockCalls;
        this.totalMs += ms;
        this.worstMs = Math.max(this.worstMs, ms);
        if (++this.writes >= REPORT_EVERY_WRITES) {
            BastionRouteReport.writeStats(this.writes, this.calls, this.totalMs / this.writes, this.worstMs);
            this.writes = 0;
            this.calls = 0;
            this.totalMs = 0.0;
            this.worstMs = 0.0;
        }
    }
}
