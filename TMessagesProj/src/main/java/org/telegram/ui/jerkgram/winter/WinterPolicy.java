package org.telegram.ui.jerkgram.winter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// JG: Local presentation only. Peer IDs here are real user IDs, never account slots.
final class WinterPolicy {
    static final long PIXI = 550974466L;
    static final long ANATOLII = 509394369L;
    static final long JERKANDRDEV = 8709195199L;

    static boolean show(int mode, int areas, int area) {
        return mode != 0 && (areas & area) != 0;
    }

    static float snowRate(int mode, int level, boolean saving, boolean reduced) {
        if ((mode & 1) == 0) return 0;
        return (mode == 3 ? 7.2f : 10f) * (.5f + level * .5f) / (saving || reduced ? 3 : 1);
    }

    static float flightRate(int mode, int level, boolean saving, boolean reduced, boolean hot) {
        if ((mode & 2) == 0 || reduced) return 0;
        return (mode == 3 ? 2.8f : 10f) * (.5f + level * .5f) / (saving ? 3 : hot ? 2 : 1);
    }

    enum Art { OFF, CHIME, FROST, POLE, CROSS, WIRED, KASUMI, ARGENT2, PAIR }
    enum Others { NONE, MINE, RANDOM, CHIME, FROST, POLE }
    private static final Art[] TRIO = { Art.CHIME, Art.FROST, Art.POLE };

    static List<Art> catalog(long owner) {
        ArrayList<Art> result = new ArrayList<>();
        result.add(Art.OFF);
        result.addAll(Arrays.asList(TRIO));
        if (owner == PIXI) {
            result.addAll(Arrays.asList(Art.CROSS, Art.WIRED, Art.KASUMI, Art.ARGENT2, Art.PAIR));
        } else if (owner == ANATOLII || owner == JERKANDRDEV) {
            result.add(automatic(owner));
        }
        return result;
    }

    private static Art automatic(long user) {
        if (user == PIXI) return Art.PAIR;
        if (user == ANATOLII) return Art.KASUMI;
        if (user == JERKANDRDEV) return Art.ARGENT2;
        return Art.OFF;
    }

    static Art stable(long peer) {
        long packed = (peer & 0xffffffffL) | ((peer >>> 32) << 35);
        long x = packed + 0x9e3779b97f4a7c15L;
        x = (x ^ (x >>> 30)) * 0xbf58476d1ce4e5b9L;
        x = (x ^ (x >>> 27)) * 0x94d049bb133111ebL;
        x ^= x >>> 31;
        // Unsigned remainder, also on API 23.
        return TRIO[(int) (((x >>> 1) % 3 * 2 + (x & 1)) % 3)];
    }

    static Art resolve(long owner, long target, boolean enabled, Art own, Art exception,
                       Others others, boolean crossThisVisit) {
        if (!enabled || owner <= 0 || target <= 0) return Art.OFF;
        List<Art> allowed = catalog(owner);
        Art mine = allowed.contains(own) ? own : automatic(owner);
        Art chosen;
        if (owner == target) {
            chosen = mine;
        } else if (allowed.contains(exception)) {
            chosen = exception;
        } else if (automatic(target) != Art.OFF) {
            chosen = automatic(target);
        } else {
            switch (others) {
                case MINE: chosen = mine; break;
                case RANDOM: chosen = stable(target); break;
                case CHIME: chosen = Art.CHIME; break;
                case FROST: chosen = Art.FROST; break;
                case POLE: chosen = Art.POLE; break;
                default: chosen = Art.OFF;
            }
        }
        return chosen == Art.PAIR ? (crossThisVisit ? Art.CROSS : Art.WIRED) : chosen;
    }
}
