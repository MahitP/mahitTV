package org.json;

import java.util.ArrayList;
import java.util.List;

/** Test-only stand-in for Android's JSONArray: the calls HomeData's parser makes, with the same signatures. */
public class JSONArray {
    final List<Object> values = new ArrayList<>();

    public JSONArray() {}

    public JSONArray(java.util.Collection<?> all) { values.addAll(all); }

    public JSONArray(String json) throws JSONException {
        Object v = new JSONObject.Parser(json).value();
        if (!(v instanceof JSONArray)) throw new JSONException("not an array");
        values.addAll(((JSONArray) v).values);
    }

    public String optString(int i) { return optString(i, ""); }

    public String optString(int i, String fallback) {
        Object v = opt(i);
        return v == null || v == JSONObject.NULL ? fallback : String.valueOf(v);
    }

    public long optLong(int i) { return opt(i) instanceof Number ? ((Number) opt(i)).longValue() : 0; }

    public boolean optBoolean(int i) { return Boolean.TRUE.equals(opt(i)); }

    public JSONArray optJSONArray(int i) {
        Object v = opt(i);
        return v instanceof JSONArray ? (JSONArray) v : null;
    }

    @Override public String toString() {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) b.append(',');
            JSONObject.write(b, values.get(i));
        }
        return b.append(']').toString();
    }

    public JSONArray put(Object value) { values.add(value); return this; }
    public JSONArray put(boolean value) { return put((Object) value); }
    public JSONArray put(int value) { return put((Object) value); }
    public JSONArray put(long value) { return put((Object) value); }
    public JSONArray put(double value) { return put((Object) value); }

    public int length() { return values.size(); }

    public boolean isNull(int i) { return i < 0 || i >= values.size() || values.get(i) == JSONObject.NULL; }

    public Object opt(int i) { return i < 0 || i >= values.size() ? null : values.get(i); }

    public Object get(int i) throws JSONException {
        Object v = opt(i);
        if (v == null) throw new JSONException("no value at " + i);
        return v;
    }

    public String getString(int i) throws JSONException { return String.valueOf(get(i)); }

    public double getDouble(int i) throws JSONException {
        Object v = get(i);
        if (!(v instanceof Number)) throw new JSONException("not a number at " + i);
        return ((Number) v).doubleValue();
    }

    public int getInt(int i) throws JSONException { return (int) getDouble(i); }

    public double optDouble(int i) { return optDouble(i, Double.NaN); }

    public double optDouble(int i, double fallback) {
        Object v = opt(i);
        return v instanceof Number ? ((Number) v).doubleValue() : fallback;
    }

    public int optInt(int i) { return optInt(i, 0); }

    public int optInt(int i, int fallback) {
        Object v = opt(i);
        return v instanceof Number ? ((Number) v).intValue() : fallback;
    }

    public JSONObject getJSONObject(int i) throws JSONException {
        Object v = get(i);
        if (!(v instanceof JSONObject)) throw new JSONException("not an object at " + i);
        return (JSONObject) v;
    }

    public JSONObject optJSONObject(int i) {
        Object v = opt(i);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }
}
