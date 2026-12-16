package android.widget;

import android.content.Context;

public final class Toast {
    public static final int LENGTH_LONG = 1;
    public static String last;
    private final String message;

    private Toast(String message) { this.message = message; }

    public static Toast makeText(Context context, String message, int duration) {
        return new Toast(message);
    }

    public void show() { last = message; }
}
