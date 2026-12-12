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

import java.util.HashMap;
import java.util.Map;

final class BastionLogThrottle {
    private static final long WINDOW_MS = 1000;
    private static final Map<String, Entry> ENTRIES = new HashMap<>();

    private static final class Entry {
        private long lastMs;
        private int held;
    }

    private BastionLogThrottle() {}

    static synchronized void log(String event, String message) {
        if (!FlightLog.enabled()) {
            return;
        }
        final long now = System.currentTimeMillis();
        final Entry entry = ENTRIES.computeIfAbsent(event, key -> new Entry());
        if (now - entry.lastMs < WINDOW_MS) {
            entry.held++;
            return;
        }
        FlightLog.log(entry.held == 0 ? message : message + " (" + entry.held + " more since the last line)");
        entry.lastMs = now;
        entry.held = 0;
    }
}
