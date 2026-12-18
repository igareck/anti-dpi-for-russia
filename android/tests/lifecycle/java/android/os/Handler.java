package android.os;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Handler {
    public static final ExecutorService MAIN = Executors.newSingleThreadExecutor(callback -> {
        Thread thread = new Thread(callback, "fake-android-main");
        thread.setDaemon(true);
        return thread;
    });

    public Handler(Looper looper) {}

    public boolean post(Runnable callback) {
        MAIN.execute(() -> Looper.dispatchMain(callback));
        return true;
    }
}
