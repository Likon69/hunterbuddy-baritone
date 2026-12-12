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

final class BastionScanStats {
    private static final int REPORT_EVERY_CHUNKS = 200;

    private int chunks;
    private double scanTotalMs;
    private double scanWorstMs;
    private int rebuilds;
    private double rebuildTotalMs;
    private double rebuildWorstMs;

    void recordScan(double ms) {
        this.scanTotalMs += ms;
        this.scanWorstMs = Math.max(this.scanWorstMs, ms);
        if (++this.chunks >= REPORT_EVERY_CHUNKS) {
            BastionZoneReport.scanStats(this.chunks, this.scanTotalMs / this.chunks, this.scanWorstMs,
                    this.rebuilds, this.rebuilds == 0 ? 0.0 : this.rebuildTotalMs / this.rebuilds, this.rebuildWorstMs);
            this.chunks = 0;
            this.scanTotalMs = 0.0;
            this.scanWorstMs = 0.0;
            this.rebuilds = 0;
            this.rebuildTotalMs = 0.0;
            this.rebuildWorstMs = 0.0;
        }
    }

    void recordRebuild(double ms) {
        this.rebuilds++;
        this.rebuildTotalMs += ms;
        this.rebuildWorstMs = Math.max(this.rebuildWorstMs, ms);
    }
}
