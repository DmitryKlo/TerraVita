package dev.terravita;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import static dev.terravita.JsonInput.*;

/** Only /terravita config set and unset write here. They never rewrite the
 * operator's own JSON. A failed validation or atomic move leaves both copies intact. */
final class RuleOverrides {
    private static final String FILE="terravita-overrides.json";
    record Change(Rule rule,String value) {}
    private final Path path;
    private final JsonObject document;

    private RuleOverrides(Path path,JsonObject document) {
        this.path=path; this.document=document;
    }

    static RuleOverrides load(Path folder,Change change,RuleBuilder builder) throws IOException {
        Path file=folder.resolve(FILE);
        if (change==null && Files.notExists(file)) return null;
        JsonObject doc;
        if (Files.exists(file,LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))
                throw new IllegalArgumentException(FILE+" must be a regular file");
            try (var reader=Files.newBufferedReader(file)) {
                doc=read(reader);
                keys(doc,"format","settings");
                if (integer(doc,"format",0,1,1)!=1) throw new IllegalArgumentException("Missing format");
            }
        } else {
            doc=new JsonObject();
            doc.addProperty("format",1);
        }
        if (!doc.has("settings")) doc.add("settings",new JsonObject());
        var settings=object(doc.get("settings"),"settings");
        if (change!=null) {
            if (change.value==null) settings.remove(change.rule.key);
            else if (change.rule.toggle) {
                if (!change.value.equals("true") && !change.value.equals("false"))
                    throw new IllegalArgumentException(change.rule.key+" expects true or false");
                settings.addProperty(change.rule.key,Boolean.parseBoolean(change.value));
            } else {
                try {
                    if (change.value.length()>64) throw new NumberFormatException();
                    settings.addProperty(change.rule.key,new java.math.BigDecimal(change.value));
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException(change.rule.key+" expects a finite number");
                }
            }
        }
        builder.apply("serverconfig/"+FILE,doc);
        return new RuleOverrides(file,doc);
    }

    void save() throws IOException {
        var parent=path.getParent();
        Files.createDirectories(parent);
        var tmp=Files.createTempFile(parent,".terravita-",".tmp");
        try {
            Files.writeString(tmp,new GsonBuilder().setPrettyPrinting().create().toJson(document)+"\n");
            Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }
}
