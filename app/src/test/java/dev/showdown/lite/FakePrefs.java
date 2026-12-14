package dev.showdown.lite;

import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** SharedPreferences kept in a map, for tests on the JVM. */
final class FakePrefs implements SharedPreferences {
    final Map<String, Object> map = new HashMap<>();

    @Override public Map<String, ?> getAll() { return new HashMap<>(map); }
    @Override public String getString(String k, String d) { Object v = map.get(k); return v instanceof String ? (String) v : d; }
    @SuppressWarnings("unchecked")
    @Override public Set<String> getStringSet(String k, Set<String> d) { Object v = map.get(k); return v instanceof Set ? (Set<String>) v : d; }
    @Override public int getInt(String k, int d) { Object v = map.get(k); return v instanceof Integer ? (Integer) v : d; }
    @Override public long getLong(String k, long d) { Object v = map.get(k); return v instanceof Long ? (Long) v : d; }
    @Override public float getFloat(String k, float d) { Object v = map.get(k); return v instanceof Float ? (Float) v : d; }
    @Override public boolean getBoolean(String k, boolean d) { Object v = map.get(k); return v instanceof Boolean ? (Boolean) v : d; }
    @Override public boolean contains(String k) { return map.containsKey(k); }
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { }

    @Override public Editor edit() {
        return new Editor() {
            private final Map<String, Object> put = new HashMap<>();
            private final Set<String> gone = new HashSet<>();
            private boolean clear;
            @Override public Editor putString(String k, String v) { put.put(k, v); return this; }
            @Override public Editor putStringSet(String k, Set<String> v) { put.put(k, v); return this; }
            @Override public Editor putInt(String k, int v) { put.put(k, v); return this; }
            @Override public Editor putLong(String k, long v) { put.put(k, v); return this; }
            @Override public Editor putFloat(String k, float v) { put.put(k, v); return this; }
            @Override public Editor putBoolean(String k, boolean v) { put.put(k, v); return this; }
            @Override public Editor remove(String k) { gone.add(k); return this; }
            @Override public Editor clear() { clear = true; return this; }
            @Override public boolean commit() { apply(); return true; }
            @Override public void apply() {
                synchronized (map) {
                    if (clear) map.clear();
                    for (String k : gone) map.remove(k);
                    map.putAll(put);
                }
            }
        };
    }
}
