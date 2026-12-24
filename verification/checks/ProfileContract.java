package dev.terravita;

import com.google.gson.JsonObject;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Runs on a plain JVM as part of Gradle check. No server or game bootstrap. */
public final class ProfileContract {
    private static JsonObject file(Path path) throws IOException {
        try (var input=Files.newBufferedReader(path)) { return JsonInput.read(input); }
    }
    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static void invalid(String text) throws IOException {
        try {
            JsonInput.read(new StringReader(text));
            throw new AssertionError("Invalid input accepted");
        } catch (IllegalArgumentException | IOException expected) {
            // Includes malformed syntax and duplicate object keys.
        }
    }
    public static void main(String[] args) throws IOException {
        var examples=Path.of("examples");
        var schema=file(examples.resolve("terravita.schema.json"));
        var defs=schema.getAsJsonObject("$defs");
        var fields=defs.getAsJsonObject("settings").getAsJsonObject("properties");
        String reference=Files.readString(Path.of("CONFIG.md"));
        var names=new HashSet<>(fields.keySet());
        for (Rule r:Rule.values()) {
            check(names.remove(r.key),"Missing setting "+r.key);
            var field=fields.getAsJsonObject(r.key);
            String type=r.toggle?"boolean":r.integral()?"integer":"number";
            check(field.get("type").getAsString().equals(type),"Setting type "+r.key);
            var value=field.get("default").getAsJsonPrimitive();
            if (r.toggle) check(value.isBoolean() && value.getAsBoolean()==(r.initial.intValue()!=0),r.key);
            else {
                check(value.getAsDouble()==r.initial.doubleValue(),"Default "+r.key);
                check(field.get("minimum").getAsDouble()==r.min && field.get("maximum").getAsDouble()==r.max,
                        "Range "+r.key);
                check(r.initial.doubleValue()>=r.min && r.initial.doubleValue()<=r.max,"Invalid default "+r.key);
            }
            check(reference.contains("| `"+r.key+"` | "+type+" | `"+value+"` |"),"Reference "+r.key);
        }
        check(names.isEmpty(),"Unexpected settings "+names);
        var profiles=new ArrayList<Path>();
        profiles.add(examples.resolve("terravita.json"));
        try (var files=Files.walk(examples.resolve("river-garden/data"))) {
            files.filter(p->p.toString().endsWith(".json") && p.getParent().endsWith("profiles"))
                    .forEach(profiles::add);
        }
        check(profiles.size()>=2,"Expected the example pack");
        for (var source:profiles) {
            var json=file(source);
            check(json.get("format").getAsInt()==1,"Profile format "+source);
            if (json.has("settings")) for (String name:json.getAsJsonObject("settings").keySet())
                check(fields.has(name),"Unknown setting in "+source+" "+name);
        }
        invalid("{\"format\":1,\"format\":1}");
        invalid("{\"settings\":{\"x\":0,\"x\":1}}");
        invalid("{\"x\":NaN}");
        invalid("{\"x\":null}");
        invalid("{}{}");
        invalid("{\"x\":[[[[[[[[[]]]]]]]]]}");
        invalid(" ".repeat(JsonInput.MAX_CHARS)+"{}");
        System.out.println("PROFILE_PASS settings="+fields.size()+" examples="+profiles.size());
    }
}
