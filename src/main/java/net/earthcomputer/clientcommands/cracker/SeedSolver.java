package net.earthcomputer.clientcommands.cracker;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the player's RNG state from the velocities of thrown items. Each throw uses four
 * nextFloat() calls: angle, horizontal speed, and two for the vertical speed. Every call is a
 * linear function of the starting state, so the possible states are points of a lattice inside
 * a small box. The lattice is reduced (LLL) and the points in the box are listed.
 */
public final class SeedSolver {
    private static final long M = 0x5deece66dL;
    private static final long MASK = (1L << 48) - 1;
    private static final double TWO48 = 281474976710656.0;

    /** Velocity as sent by the server, plus the part of it that does not depend on the RNG. */
    public static final class Throw {
        final int vx, vy, vz;
        final double baseX, baseY, baseZ;

        public Throw(int vx, int vy, int vz, double baseX, double baseY, double baseZ) {
            this.vx = vx;
            this.vy = vy;
            this.vz = vz;
            this.baseX = baseX;
            this.baseY = baseY;
            this.baseZ = baseZ;
        }
    }

    /** Returns the state after all the throws, or null if it is not uniquely determined. */
    public static Long solve(List<Throw> throwList) {
        // coordinate i is (mul[i] * s + add[i]) mod 2^48, and lies in center[i] +- half[i]
        List<long[]> lines = new ArrayList<>();
        List<double[]> boxes = new ArrayList<>();
        long mul = 1, add = 0;
        for (Throw t : throwList) {
            long[] a = new long[4];
            long[] c = new long[4];
            for (int i = 0; i < 4; i++) {
                mul = (mul * M) & MASK;
                add = (add * M + 0xbL) & MASK;
                a[i] = mul;
                c[i] = add;
            }
            double[] x = range(t.vx, t.baseX);
            double[] y = range(t.vy, t.baseY);
            double[] z = range(t.vz, t.baseZ);

            double nearX = Math.max(0, Math.max(x[0], -x[1])), nearZ = Math.max(0, Math.max(z[0], -z[1]));
            double farX = Math.max(-x[0], x[1]), farZ = Math.max(-z[0], z[1]);
            double min = Math.hypot(nearX, nearZ), max = Math.min(0.02, Math.hypot(farX, farZ));
            constrain(lines, boxes, a[1], c[1], min / 0.02, max / 0.02);
            if (min > 0) {
                double mid = Math.atan2(z[0] + z[1], x[0] + x[1]);
                double lo = 0, hi = 0;
                for (double cx : x) {
                    for (double cz : z) {
                        double d = Math.IEEEremainder(Math.atan2(cz, cx) - mid, 2 * Math.PI);
                        lo = Math.min(lo, d);
                        hi = Math.max(hi, d);
                    }
                }
                constrain(lines, boxes, a[0], c[0], (mid + lo) / (2 * Math.PI), (mid + hi) / (2 * Math.PI));
            }
            constrain(lines, boxes, (a[2] - a[3]) & MASK, (c[2] - c[3]) & MASK, y[0] / 0.1, y[1] / 0.1);
        }

        int n = lines.size();
        if (n < 9) {
            return null;
        }
        long[][] basis = new long[n][n];
        long[] seeds = new long[n];
        for (int i = 0; i < n; i++) {
            basis[0][i] = lines.get(i)[0];
        }
        seeds[0] = 1;
        // the other rows are multiples of 2^48; row 0 takes the place of the first of them
        long first = basis[0][0];
        long inverse = first;
        for (int i = 0; i < 6; i++) {
            inverse *= 2 - first * inverse;
        }
        if ((first & 1) == 0) {
            return null;
        }
        for (int i = 0; i < n; i++) {
            basis[0][i] = signed(basis[0][i] * inverse);
        }
        seeds[0] = inverse & MASK;
        for (int i = 1; i < n; i++) {
            basis[i][i] = 1L << 48;
        }

        double[] weight = new double[n];
        double[] target = new double[n];
        for (int i = 0; i < n; i++) {
            weight[i] = 1 / boxes.get(i)[1];
            long wanted = ((long) boxes.get(i)[0] - lines.get(i)[1]) & MASK;
            target[i] = signed(wanted) * weight[i];
        }
        reduce(basis, seeds, weight);

        double[][] mu = new double[n][n];
        double[] norm = new double[n];
        double[][] star = orthogonalise(basis, weight, mu, norm);
        double[] projected = new double[n];
        for (int i = 0; i < n; i++) {
            projected[i] = dot(target, star[i]) / norm[i];
        }
        List<Long> found = new ArrayList<>();
        int[] budget = { 2000000 };
        enumerate(n - 1, n * 1.05, new long[n], projected, mu, norm, seeds, throwList, found, budget);
        if (found.size() != 1) {
            return null;
        }
        long state = found.get(0);
        for (int i = 0; i < throwList.size() * 4; i++) {
            state = (state * M + 0xbL) & MASK;
        }
        return state;
    }

    private static void enumerate(int k, double left, long[] coeff, double[] projected, double[][] mu, double[] norm,
            long[] seeds, List<Throw> throwList, List<Long> found, int[] budget) {
        double center = projected[k];
        for (int j = k + 1; j < coeff.length; j++) {
            center -= mu[j][k] * coeff[j];
        }
        double reach = Math.sqrt(left / norm[k]);
        for (long v = (long) Math.ceil(center - reach); v <= center + reach && found.size() < 2; v++) {
            if (--budget[0] < 0) {
                return;
            }
            coeff[k] = v;
            double rest = left - (v - center) * (v - center) * norm[k];
            if (k > 0) {
                enumerate(k - 1, rest, coeff, projected, mu, norm, seeds, throwList, found, budget);
            } else {
                long seed = 0;
                for (int j = 0; j < coeff.length; j++) {
                    seed += coeff[j] * seeds[j];
                }
                seed &= MASK;
                if (matches(seed, throwList) && !found.contains(seed)) {
                    found.add(seed);
                }
            }
        }
        coeff[k] = 0;
    }

    /** Replays the throws the way the 1.12 server computes them. */
    static boolean matches(long state, List<Throw> throwList) {
        for (Throw t : throwList) {
            float[] r = new float[4];
            for (int i = 0; i < 4; i++) {
                state = (state * M + 0xbL) & MASK;
                r[i] = (int) (state >>> 24) / (float) (1 << 24);
            }
            float angle = r[0] * ((float) Math.PI * 2F);
            float speed = 0.02F * r[1];
            double x = t.baseX + Math.cos(angle) * speed;
            double y = t.baseY + (r[2] - r[3]) * 0.1F;
            double z = t.baseZ + Math.sin(angle) * speed;
            if ((int) (x * 8000) != t.vx || (int) (y * 8000) != t.vy || (int) (z * 8000) != t.vz) {
                return false;
            }
        }
        return true;
    }

    /** Which random parts give this packet value (the server rounds towards zero). */
    private static double[] range(int sent, double base) {
        double lo = sent > 0 ? sent : sent - 1;
        double hi = sent < 0 ? sent : sent + 1;
        return new double[] { lo / 8000 - base - 1e-7, hi / 8000 - base + 1e-7 };
    }

    private static void constrain(List<long[]> lines, List<double[]> boxes, long mul, long add, double lo, double hi) {
        lines.add(new long[] { mul, add });
        boxes.add(new double[] { (lo + hi) / 2 * TWO48, Math.max((hi - lo) / 2, 1e-6) * TWO48 });
    }

    private static long signed(long value) {
        return (value << 16) >> 16;
    }

    private static double dot(double[] a, double[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    private static double[][] orthogonalise(long[][] basis, double[] weight, double[][] mu, double[] norm) {
        int n = basis.length;
        double[][] star = new double[n][n];
        for (int i = 0; i < n; i++) {
            double[] v = new double[n];
            for (int c = 0; c < n; c++) {
                v[c] = basis[i][c] * weight[c];
            }
            star[i] = v.clone();
            for (int j = 0; j < i; j++) {
                mu[i][j] = dot(v, star[j]) / norm[j];
                for (int c = 0; c < n; c++) {
                    star[i][c] -= mu[i][j] * star[j][c];
                }
            }
            norm[i] = dot(star[i], star[i]);
        }
        return star;
    }

    private static void reduce(long[][] basis, long[] seeds, double[] weight) {
        int n = basis.length;
        double[][] mu = new double[n][n];
        double[] norm = new double[n];
        orthogonalise(basis, weight, mu, norm);
        for (int k = 1, steps = 0; k < n && steps < 20000; steps++) {
            for (int j = k - 1; j >= 0; j--) {
                long q = Math.round(mu[k][j]);
                if (q != 0) {
                    for (int c = 0; c < n; c++) {
                        basis[k][c] -= q * basis[j][c];
                    }
                    seeds[k] = (seeds[k] - q * seeds[j]) & MASK;
                    orthogonalise(basis, weight, mu, norm);
                }
            }
            if (norm[k] >= (0.99 - mu[k][k - 1] * mu[k][k - 1]) * norm[k - 1]) {
                k++;
            } else {
                long[] row = basis[k];
                basis[k] = basis[k - 1];
                basis[k - 1] = row;
                long seed = seeds[k];
                seeds[k] = seeds[k - 1];
                seeds[k - 1] = seed;
                orthogonalise(basis, weight, mu, norm);
                k = Math.max(1, k - 1);
            }
        }
    }
}
