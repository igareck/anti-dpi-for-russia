package android.os;
import java.util.HashMap;
import java.util.Map;

public class Bundle {
    private final Map<String,Object> data=new HashMap<>();
    public String getString(String k){return getString(k,null);}
    public String getString(String k,String fallback){return (String)data.getOrDefault(k,fallback);}
    public void putString(String k,String v){data.put(k,v);}
    public void putLong(String k,long v){data.put(k,v);}
    public long getLong(String k){return getLong(k,0);}
    public long getLong(String k,long fallback){return (Long)data.getOrDefault(k,fallback);}
    public void putBoolean(String k,boolean v){data.put(k,v);}
    public boolean getBoolean(String k){return (Boolean)data.getOrDefault(k,false);}
    public boolean containsKey(String k){return data.containsKey(k);}
}
