package dev.terravita;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.*;
import java.math.BigDecimal;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;

/** Gson's default object parser silently accepts duplicate keys. Fail the entire
 * candidate instead, including for malformed data supplied by another mod. */
final class JsonInput {
    static final int MAX_CHARS=262144;
    static JsonObject read(Reader input) throws IOException {
        char[] buf=new char[4096];
        var text=new StringBuilder();
        for (int count;(count=input.read(buf))!=-1;) {
            if (text.length()+count>MAX_CHARS)
                throw new IllegalArgumentException("Profile exceeds "+MAX_CHARS+" characters");
            text.append(buf,0,count);
        }
        try (var reader=new JsonReader(new StringReader(text.toString()))) {
            var value=parse(reader,0);
            if (reader.peek()!=JsonToken.END_DOCUMENT) throw new IllegalArgumentException("Trailing data");
            return object(value,"profile");
        }
    }
    private static JsonElement parse(JsonReader r,int depth) throws IOException {
        if (depth>8) throw new IllegalArgumentException("Too many levels at "+r.getPath());
        switch(r.peek()) {
            case BEGIN_OBJECT -> {
                var o=new JsonObject();
                r.beginObject();
                while (r.hasNext()) {
                    var name=r.nextName();
                    if (o.has(name)) throw new IllegalArgumentException("Duplicate key "+r.getPath());
                    o.add(name,parse(r,depth+1));
                }
                r.endObject();
                return o;
            }
            case BEGIN_ARRAY -> {
                var a=new JsonArray();
                r.beginArray();
                while (r.hasNext()) a.add(parse(r,depth+1));
                r.endArray();
                return a;
            }
            case STRING -> { return new JsonPrimitive(r.nextString()); }
            case NUMBER -> {
                String token=r.nextString();
                if (token.length()>64) throw new IllegalArgumentException("Number too long at "+r.getPath());
                return new JsonPrimitive(new BigDecimal(token));
            }
            case BOOLEAN -> { return new JsonPrimitive(r.nextBoolean()); }
            default -> throw new IllegalArgumentException("Unexpected "+r.peek()+" at "+r.getPath());
        }
    }
    static JsonObject object(JsonElement value,String where) {
        if (!value.isJsonObject()) throw new IllegalArgumentException(where+" must be an object");
        return value.getAsJsonObject();
    }
    static void keys(JsonObject o,String... names) {
        var valid=Set.of(names);
        for (var key:o.keySet()) if (!valid.contains(key)) throw new IllegalArgumentException("Unknown key "+key);
    }
    static boolean flag(JsonObject o,String key,boolean fallback) {
        if (!o.has(key)) return fallback;
        var v=o.get(key);
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException(key+" must be a boolean");
        return v.getAsBoolean();
    }
    static double number(JsonObject o,String key,double fallback,double min,double max) {
        if (!o.has(key)) return fallback;
        var v=o.get(key);
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException(key+" must be a number");
        double d=v.getAsDouble();
        if (!Double.isFinite(d) || d<min || d>max)
            throw new IllegalArgumentException(key+" must be in ["+min+", "+max+"]");
        return d;
    }
    static int integer(JsonObject o,String key,int fallback,int min,int max) {
        if (!o.has(key)) return fallback;
        number(o,key,fallback,min,max);
        try { return o.get(key).getAsBigDecimal().intValueExact(); }
        catch (ArithmeticException ex) { throw new IllegalArgumentException(key+" must be an integer"); }
    }
    static String string(JsonElement v,String key) {
        if (v==null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException(key+" must be a string");
        return v.getAsString();
    }
    static ResourceLocation id(String name) {
        var id=ResourceLocation.tryParse(name);
        if (id==null || name.length()>255 || !name.equals(id.toString()) || id.getPath().isEmpty())
            throw new IllegalArgumentException("Expected namespace:path, got "+name);
        return id;
    }
}
