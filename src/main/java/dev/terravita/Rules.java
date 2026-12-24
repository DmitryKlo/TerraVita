package dev.terravita;

import com.google.gson.*;
import com.mojang.logging.LogUtils;
import dev.terravita.api.RegisterProfilesEvent;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import dev.terravita.api.RulesChangedEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import static dev.terravita.JsonInput.*;

final class Rules {
    record Snapshot(long revision,Map<Rule,Number> settings,Map<Species,Species.Profile> profiles,
                    Map<Species,Species.Material> materials,Map<ResourceLocation,Species> byId,
                    Map<ResourceLocation,Species> items,
                    Map<Block,Soils.Ground> soils,
                    Map<ResourceLocation,dev.terravita.api.TerraVitaApi.BiomeClimate> biomes,
                    Map<Block,Map<Block,Species>> recognition,List<String> sources) {}
    record Result(boolean ok,String message) {}
    private record Layer(String name,JsonObject data,int priority) {}

    private static final Snapshot BASE=new RuleBuilder(net.minecraft.core.RegistryAccess.EMPTY).finish(0);
    private static volatile Snapshot active=BASE;
    private static MinecraftServer owner;
    private static String error="";
    private static boolean loading;

    static Snapshot current() { return active; }
    static boolean owns(MinecraftServer server) { return server==owner; }

    static void start(MinecraftServer server) {
        active=BASE;
        owner=server;
        error="";
        reload(server,true);
    }
    static void stop() {
        active=BASE;
        owner=null;
        EcosystemBridge.invalidate();
        Species.clearCustom();
    }

    // The initial resource load precedes ServerAboutToStartEvent. Apply later
    // packs only on global sync after vanilla successfully committed the reload.
    static void sync(OnDatapackSyncEvent event) {
        if (event.getPlayer()==null && owner!=null && event.getPlayerList().getServer()==owner)
            reload(owner,true);
    }
    private static Layer read(String name,Reader stream) throws IOException {
        try (stream) {
            var o=JsonInput.read(stream);
            keys(o,"$schema","format","requires","priority","settings","species","items","soils","biomes");
            if (o.has("$schema")) string(o.get("$schema"),"$schema");
            if (integer(o,"format",0,1,1)!=1) throw new IllegalArgumentException("Missing format: 1");
            if (o.has("requires")) {
                if (!o.get("requires").isJsonArray()) throw new IllegalArgumentException("requires must be an array");
                var required=new HashSet<String>();
                for (var mod:o.getAsJsonArray("requires")) {
                    var id=string(mod,"requires");
                    if (!id.matches("[a-z][a-z0-9_]{1,63}") || !required.add(id))
                        throw new IllegalArgumentException("Expected distinct mod ids in requires");
                }
                if (!required.stream().allMatch(ModList.get()::isLoaded)) return null;
            }
            return new Layer(name,o,integer(o,"priority",0,-10000,10000));
        } catch (IllegalArgumentException | IOException ex) {
            throw new IllegalArgumentException(name+": "+ex.getMessage(),ex);
        }
    }
    private static void apply(RuleBuilder builder,Layer layer) {
        if (layer!=null) builder.apply(layer.name,layer.data);
    }
    private static Path worldConfig(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("serverconfig");
    }
    private static void file(RuleBuilder builder,Path path,String name) throws IOException {
        if (Files.notExists(path)) return;
        apply(builder,read(name,Files.newBufferedReader(path)));
    }

    private static Snapshot load(MinecraftServer server,RuleOverrides.Change change) throws IOException {
        RuleBuilder builder=new RuleBuilder(server.registryAccess());
        var event=Callbacks.post(new RegisterProfilesEvent());
        for (var e:event.profiles().entrySet())
            apply(builder,read("mod/"+e.getKey(),new StringReader(e.getValue())));
        file(builder,FMLPaths.CONFIGDIR.get().resolve("terravita.json"),"config/terravita.json");
        var layers=new ArrayList<Layer>();
        var files=server.getResourceManager().listResources("terravita/profiles",k->k.getPath().endsWith(".json"));
        for (var e:files.entrySet()) {
            var layer=read(e.getKey().toString(),e.getValue().openAsReader());
            if (layer!=null) layers.add(layer);
        }
        layers.sort(Comparator.comparingInt(Layer::priority).thenComparing(Layer::name));
        layers.forEach(l->apply(builder,l));
        file(builder,worldConfig(server).resolve("terravita.json"),"serverconfig/terravita.json");
        var overrides=RuleOverrides.load(worldConfig(server),change,builder);
        var snapshot=builder.finish(active.revision()+1);
        if (change!=null) overrides.save();
        return snapshot;
    }

    static String status() {
        return "revision="+active.revision()+" species="+active.profiles().size()+" soils="+active.soils().size()
                +" biomes="+active.biomes().size()+" items="+active.items().size()+" sources="+active.sources()+(error.isEmpty()?"":" last_error="+error);
    }

    static Result reload(MinecraftServer server,boolean commit) { return update(server,commit,null); }
    static Result edit(MinecraftServer server,RuleOverrides.Change change) { return update(server,true,change); }

    private static Result update(MinecraftServer server,boolean commit,RuleOverrides.Change change) {
        if (loading || Callbacks.dispatching() || server!=owner || !server.isSameThread()) return new Result(false,"Server is not ready");
        loading=true;
        try {
            Snapshot candidate;
            try {
                candidate=load(server,change);
            } catch (IOException | IllegalArgumentException | IllegalStateException ex) {
                String message=Objects.toString(ex.getMessage(),ex.getClass().getSimpleName());
                if (message.length()>512) message=message.substring(0,512);
                if (commit && change==null) error=message;
                LogUtils.getLogger().warn("[TerraVita] Rules rejected, retaining revision {}: {}",active.revision(),message);
                return new Result(false,message);
            }
            if (!commit) return new Result(true,"Validated "+candidate.sources());
            active=candidate;
            error="";
            NaturalTrees.indexSpecies();
            Callbacks.post(new RulesChangedEvent(server,candidate.revision()));
            LogUtils.getLogger().info("[TerraVita] Rules applied: {}",status());
            return new Result(true,status());
        } finally { loading=false; }
    }

    static Result export(MinecraftServer server) {
        var path=worldConfig(server).resolve("terravita-export.json");
        try {
            Files.createDirectories(path.getParent());
            String contents=ProfileExport.render(active);
            if (contents.length()>MAX_CHARS) return new Result(false,"Profile too large for a single file");
            Files.writeString(path,contents,StandardOpenOption.CREATE_NEW);
            return new Result(true,"Saved serverconfig/terravita-export.json");
        } catch (FileAlreadyExistsException e) {
            return new Result(false,"Move the existing serverconfig/terravita-export.json first");
        } catch (IOException e) { return new Result(false,e.getMessage()); }
    }
}
