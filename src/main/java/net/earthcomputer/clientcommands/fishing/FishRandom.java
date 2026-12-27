package net.earthcomputer.clientcommands.fishing;

import java.util.UUID;

/** The bobber's Random: its UUID is made from the first two nextLong() calls. */
public final class FishRandom {
    private static final long M = 0x5deece66dL;
    private static final long MASK = (1L << 48) - 1;

    public static long advance(long state) {
        return (state * M + 0xbL) & MASK;
    }

    /** Returns the state after the UUID was made, or -1 if it cannot be found. */
    public static long crack(UUID uuid) {
        long most = uuid.getMostSignificantBits();
        long least = uuid.getLeastSignificantBits();
        // nextLong is (first << 32) + second, with second signed; bits 12-15 were overwritten
        int second = (int) most;
        int first = (int) ((most - second) >>> 32);
        for (int low = 0; low < 65536; low++) {
            long state = (((long) first << 16) & MASK) | low;
            long next = advance(state);
            int guess = (int) (next >>> 16);
            if ((guess & 0xffff0fff) != (second & 0xffff0fff)) {
                continue;
            }
            // the sign of the real second half decides whether one was borrowed from the first
            long s = next;
            long high = advance(s);
            s = advance(high);
            long nextLong = ((long) (int) (high >>> 16) << 32) + (int) (s >>> 16);
            if ((nextLong & 0x3fffffffffffffffL | Long.MIN_VALUE) == least) {
                return s;
            }
        }
        return -1;
    }
}
