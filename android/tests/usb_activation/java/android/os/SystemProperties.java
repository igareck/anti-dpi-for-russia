package android.os;

public final class SystemProperties {
    public static String config = "";
    public static String state = "";
    public static String defaultConfig = "adb";
    public static String samsungDefault = "";

    public static String get(String key) {
        switch (key) {
            case "sys.usb.config": return config;
            case "sys.usb.state": return state;
            case "persist.sys.usb.config": return defaultConfig;
            case "persist.sys.usb.q_config": return samsungDefault;
            default: return "";
        }
    }
}
