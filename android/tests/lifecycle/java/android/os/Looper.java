package android.os;

public class Looper {
    private static final Looper MAIN = new Looper();
    private static final ThreadLocal<Looper> CURRENT = new ThreadLocal<>();

    public static Looper getMainLooper() { return MAIN; }
    public static Looper myLooper() { return CURRENT.get(); }

    static void dispatchMain(Runnable callback) {
        CURRENT.set(MAIN);
        try {
            callback.run();
        } finally {
            CURRENT.remove();
        }
    }
}
