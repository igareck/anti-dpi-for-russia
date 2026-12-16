package android.content;

import android.app.NotificationManager;
import android.net.nsd.NsdManager;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;

public class Context {
    public static final int MODE_PRIVATE = 0;
    public static final String NSD_SERVICE = "nsd";
    public final NotificationManager notifications = new NotificationManager();
    public final NsdManager nsd = new NsdManager();
    private final Map<String, SharedPreferences> stores = new HashMap<>();

    public ContentResolver getContentResolver() { return new ContentResolver(); }
    public <T> T getSystemService(Class<T> kind) { return kind.cast(notifications); }
    public Object getSystemService(String name) { return nsd; }
    public Executor getMainExecutor() { return Runnable::run; }

    public SharedPreferences getSharedPreferences(String name, int mode) {
        return stores.computeIfAbsent(name, key -> new MemoryPreferences());
    }

    private static final class MemoryPreferences implements SharedPreferences {
        private final Map<String, String> values = new HashMap<>();
        public Map<String, ?> getAll() { return new HashMap<>(values); }
        public String getString(String key, String fallback) { return values.getOrDefault(key, fallback); }
        public Editor edit() {
            return new Editor() {
                public Editor putString(String key, String value) { values.put(key, value); return this; }
                public void apply() {}
                public boolean commit() { return true; }
            };
        }
    }
}
