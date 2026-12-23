package org.telegram.ui.jerkgram.winter;

import static org.telegram.ui.jerkgram.winter.WinterPolicy.*;
import static org.telegram.ui.jerkgram.winter.WinterPolicy.Art.*;

// JG: Host-side contract for the production policy. Requires no Android SDK.
public final class WinterPolicyTest {
    private static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    private static void rates() {
        for (int mode = 0; mode < 4; mode++) {
            for (int mask = 0; mask < 128; mask++) {
                for (int i = 0; i < 7; i++) {
                    check(show(mode, mask, 1 << i) == (mode > 0 && ((mask >>> i) & 1) == 1));
                }
            }
            float snow = new float[]{0, 10, 0, 7.2f}[mode];
            float flight = new float[]{0, 0, 10, 2.8f}[mode];
            for (int s = 0; s < 3; s++) {
                for (int f = 0; f < 3; f++) {
                    float a = snow * (s + 1) / 2, b = flight * (f + 1) / 2;
                    check(snowRate(mode, s, false, false) == a);
                    check(flightRate(mode, f, false, false, false) == b);
                    check(snowRate(mode, s, true, false) == a / 3);
                    check(snowRate(mode, s, false, true) == a / 3);
                    check(flightRate(mode, f, false, true, false) == 0);
                    check(flightRate(mode, f, true, false, true) == b / 3);
                    check(flightRate(mode, f, false, false, true) == b / 2);
                }
            }
        }
    }

    private static void rules() {
        long[] peers = {17L, PIXI, ANATOLII, JERKANDRDEV};
        check(catalog(17L).size() == 4 && catalog(PIXI).size() == 9);
        check(catalog(ANATOLII).size() == 5 && catalog(ANATOLII).contains(KASUMI));
        check(catalog(JERKANDRDEV).size() == 5 && catalog(JERKANDRDEV).contains(ARGENT2));
        for (boolean cross : new boolean[]{true, false}) {
            Art[] auto = {OFF, cross ? CROSS : WIRED, KASUMI, ARGENT2};
            for (long owner : peers) {
                for (int i = 0; i < peers.length; i++) {
                    long target = peers[i];
                    check(resolve(owner, target, true, null, null, Others.NONE, cross) == auto[i]);
                    check(resolve(owner, target, true, OFF, OFF, Others.FROST, cross) == OFF);
                    check(resolve(owner, target, false, FROST, CHIME, Others.POLE, cross) == OFF);
                    for (Art art : catalog(owner)) {
                        Art expected = art == PAIR ? auto[1] : art;
                        check(resolve(owner, target, true, art, art, Others.NONE, cross) == expected);
                        if (owner != target) {
                            check(resolve(owner, target, true, art, null, Others.MINE, cross)
                                    == (i == 0 ? expected : auto[i]));
                        }
                    }
                }
            }
        }
        check(resolve(17, 23, true, PAIR, CROSS, Others.MINE, true) == OFF);
        check(resolve(17, 23, true, FROST, ARGENT2, Others.MINE, true) == FROST);
        check(resolve(17, 23, true, OFF, null, Others.CHIME, false) == CHIME);
        check(resolve(17, 23, true, OFF, null, Others.RANDOM, false) == stable(23));
        check(resolve(17, -PIXI, true, CHIME, null, Others.MINE, true) == OFF);
        check(resolve(17, JERKANDRDEV & 0xffffffffL, true, null, null, Others.NONE, true) == OFF);
        check(stable(1) == POLE && stable(2) == FROST && stable(3) == CHIME);
        check(stable(1L << 32) == POLE && stable(JERKANDRDEV) == FROST && stable(99999999999L) == POLE);
    }

    public static void main(String[] args) {
        rates();
        rules();
    }
}
