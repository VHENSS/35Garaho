package zes.grh.compat;

/**
 * API&lt;=4 replacement for android.util.Pair (API 5). Tiny immutable value holder with the
 * same {@code first}/{@code second}/{@code create} shape used by the launcher.
 */
public final class LitePair<F, S> {
    public final F first;
    public final S second;

    public LitePair(F first, S second) {
        this.first = first;
        this.second = second;
    }

    public static <A, B> LitePair<A, B> create(A a, B b) {
        return new LitePair<A, B>(a, b);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof LitePair<?, ?>)) return false;
        LitePair<?, ?> other = (LitePair<?, ?>) o;
        return eq(first, other.first) && eq(second, other.second);
    }

    @Override
    public int hashCode() {
        return 31 * hash(first) + hash(second);
    }

    @Override
    public String toString() {
        return "LitePair(" + first + ", " + second + ")";
    }

    private static boolean eq(Object a, Object b) {
        return a == null ? b == null : a.equals(b);
    }

    private static int hash(Object o) {
        return o == null ? 0 : o.hashCode();
    }
}
