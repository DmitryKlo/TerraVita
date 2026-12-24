package dev.terravita;

import dev.terravita.api.*;
import dev.terravita.api.TerraVitaApi.*;
import dev.terravita.api.TerraVitaApi.Calendar;
import java.util.*;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import static dev.terravita.api.EcologyEvent.Kind.*;
import static dev.terravita.api.HabitatEditEvent.Kind.*;

/** Internal adapter. No implementation types cross the public API boundary. */
public final class EcosystemBridge {
    private EcosystemBridge() {}
    static boolean ready(ServerLevel level) {
        return level!=null && level.getServer().isSameThread() && Rules.owns(level.getServer()) &&
                TerraVita.active && level.dimension()==Level.OVERWORLD && level.getServer().overworld()==level;
    }
    private static boolean readable(ServerLevel level,BlockPos at) {
        return ready(level) && Patch.loaded(level,at)!=null;
    }
    private static boolean writable(ServerLevel level,BlockPos at) {
        return readable(level,at) && !Callbacks.dispatching() && !TerraVita.paused && !TerraVita.unverifiedClaims;
    }
    private static ResourceLocation id(Block block) { return BuiltInRegistries.BLOCK.getKey(block); }
    private static Season season(Waters.Season s) { return Season.valueOf(s.name()); }

    // Registry data only changes on a successful reload. Do not rebuild it for
    // every crop tick or let one integrated server leak its config into the next.
    private static Rules.Snapshot cached;
    private static Configuration config;
    private static Map<ResourceLocation,SpeciesInfo> catalog;
    static void invalidate() { cached=null; config=null; catalog=null; }

    private static void refresh() {
        var rules=Rules.current();
        if (rules==cached) return;
        var fields=new LinkedHashMap<String,Setting>();
        for (var r:Rule.values()) fields.put(r.key,new Setting(r.toggle?ValueType.BOOLEAN:
                r.integral()?ValueType.INTEGER:ValueType.DECIMAL,r.d(),r.initial.doubleValue(),r.min,r.max));
        var items=new LinkedHashMap<ResourceLocation,ResourceLocation>();
        rules.items().forEach((key,s)->items.put(key,s.key));
        var soils=new LinkedHashMap<ResourceLocation,Substrate>();
        rules.soils().forEach((b,g)->soils.put(id(b),new Substrate(g.drainage(),g.food(),g.humus(),g.ph())));
        config=new Configuration(rules.revision(),rules.sources(),fields,items,soils,rules.biomes());
        var species=new LinkedHashMap<ResourceLocation,SpeciesInfo>();
        for (var s:Species.all()) if (s.available()) {
            var p=s.profile();
            var t=s.traits();
            var flowers=EnumSet.noneOf(Season.class);
            for (var f:p.flowers()) flowers.add(season(f));
            var placement=p.placement();
            var sites=new Establishment(placement.biomes().names(),placement.excluded().names(),placement.substrates().names());
            var shape=p.shape();
            var architecture=new Architecture(shape.height(),shape.branching(),shape.minCrown(),shape.maxCrown());
            species.put(s.key,new SpeciesInfo(s.key,s.base().key,s.tree()?Optional.of(id(s.stem())):Optional.empty(),
                    id(s.foliage()),p.enabled(),s.evergreen(),p.pioneer(),s.tree() && p.natural(),p.nectar(),
                    flowers,TerraVitaApi.Dispersal.valueOf(t.vector().name()),s.water(),s.food(),s.light(),t.low(),t.high(),
                    t.phMin(),t.phMax(),t.resistance(),t.mature(),t.age(),p.growth(),p.size(),p.seeds(),
                    sites,s.tree()?Optional.of(architecture):Optional.empty()));
        }
        catalog=Collections.unmodifiableMap(species);
        cached=rules;
    }
    public static Map<ResourceLocation,Metric> metrics(ServerLevel l) { return Metrics.list(l); }
    public static OptionalInt measure(ServerLevel l,BlockPos at,ResourceLocation id) { return Metrics.read(l,at,id); }
    public static Optional<Configuration> configuration(ServerLevel l) {
        if (!ready(l)) return Optional.empty();
        refresh();
        return Optional.of(config);
    }
    public static Map<ResourceLocation,SpeciesInfo> species(ServerLevel l) {
        if (!ready(l)) return Map.of();
        refresh();
        return catalog;
    }
    public static Optional<ResourceLocation> speciesFor(ServerLevel l,ItemStack stack) {
        if (!ready(l) || stack.isEmpty()) return Optional.empty();
        return Optional.ofNullable(Species.fromItem(stack)).map(s->s.key);
    }
    public static Optional<Calendar> calendar(ServerLevel l) {
        if (!ready(l)) return Optional.empty();
        var c=SeasonClock.read(l);
        return Optional.of(new Calendar(season(c.season()),c.progress(),c.day(),c.dayLength(),c.ticks(),c.period(),
                c.sub(),c.external(),SeasonClock.locked(),TestMode.speed));
    }
    public static Optional<Status> status(ServerLevel l) {
        if (!ready(l)) return Optional.empty();
        return Optional.of(new Status(l.getGameTime(),TerraVita.loaded.size(),TerraVita.paused,TerraVita.unverifiedClaims,
                TerraVita.beesOnly,Dispersal.released,Dispersal.germinated,Dispersal.lost,Riverbed.eroded,
                Riverbed.transported,Riverbed.deposited,TreeGrowth.segments,Canopy.shed,Canopy.returned,Rules.current().revision()));
    }

    private record Root(BlockPos pos,Patch.Plant plant,Patch patch) {}
    private static Root root(ServerLevel l,BlockPos pos) {
        if (!readable(l,pos)) return null;
        Patch local=Patch.existing(Patch.loaded(l,pos));
        if (local==null) return null;
        Long owner=local.owners.get(pos);
        var at=owner==null?pos.immutable():BlockPos.of(owner);
        Patch data=at.equals(pos)?local:Patch.existing(Patch.loaded(l,at));
        var p=data==null?null:data.plants.get(at);
        if (p==null || !data.habitat.covered.containsKey(at) && !Flora.owned(l,at,at)) return null;
        return new Root(at,p,data);
    }

    private static Plant snapshot(ServerLevel level,BlockPos root,Patch.Plant p,Habitat habitat) {
        long now=level.getGameTime();
        var v=habitat.health.get(root);
        var health=v==null?new Health(0,0,p.stress(),0,0,0):
                new Health(v.disease,v.beetles,p.stress(),Math.max(0,v.fire-now),
                        Math.max(0,v.pollinated-now),Math.max(0,v.grazed-now));
        var s=p.species();
        var t=p.tree();
        Tree tree=null;
        Stage stage;
        int lifespan=s.traits().age();
        if (t!=null) {
            stage=t.seedling?Stage.SEEDLING:Stage.TREE;
            lifespan=t.lifeDays(s);
            tree=new Tree(t.natural,t.giant,t.seedling?0:p.blocks().size(),t.liveLeaves(),t.dormant.size(),
                    t.blockLimit,t.capacity,t.height,t.crownWidth,t.trunkWidth,t.tips.size(),t.energy,t.nextGrowth);
        } else stage=switch(p.herbStage()) {
            case 0 -> Stage.SPROUT;
            case 1 -> Stage.YOUNG;
            case 2 -> Stage.MATURE;
            default -> Stage.SENESCENT;
        };
        boolean covered=habitat.covered.containsKey(root);
        boolean flowering=s.available() && !covered && p.blooming() && s.flowers(Waters.season(level));
        return new Plant(root.immutable(),t==null?root.below():t.soil(root).immutable(),s.key,stage,
                Math.max(0,now-p.born()),lifespan,flowering,covered,s.available(),health,Optional.ofNullable(tree));
    }
    public static Optional<Plant> plantAt(ServerLevel l,BlockPos at) {
        var r=root(l,at);
        return r==null?Optional.empty():Optional.of(snapshot(l,r.pos,r.plant,r.patch.habitat));
    }
    public static Optional<Parts> parts(ServerLevel l,BlockPos at) {
        var r=root(l,at);
        if (r==null) return Optional.empty();
        var stems=r.plant.blocks().stream().filter(p->Flora.owned(l,p,r.pos)).map(BlockPos::immutable).toList();
        var t=r.plant.tree();
        if (t==null) return Optional.of(new Parts(stems,List.of(),List.of()));
        var leaves=t.leaves.stream().filter(q->!t.dormant.contains(q) && Flora.owned(l,q,r.pos))
                .map(BlockPos::immutable).toList();
        return Optional.of(new Parts(stems,leaves,t.dormant.stream().map(BlockPos::immutable).sorted().toList()));
    }
    public static List<Plant> nearby(ServerLevel l,BlockPos at,int radius) {
        if (radius<0 || radius>64) throw new IllegalArgumentException("Radius outside [0, 64]");
        if (!readable(l,at)) return List.of();
        var result=new ArrayList<Plant>();
        Habitat.visit(l,at,radius,(q,p)->{
            if (p.species().available() && Flora.owned(l,q,q) && l.getWorldBorder().isWithinBounds(q))
                result.add(snapshot(l,q,p,Habitat.read(l,q)));
        });
        result.sort(Comparator.comparingDouble((Plant p)->at.distSqr(p.root())).thenComparing(Plant::root));
        return List.copyOf(result);
    }

    private static Seeds seeds(Patch.Seeds s,long now) {
        return new Seeds(s.species().key,BlockPos.of(s.origin()),s.born(),s.age(now),s.count(),s.ashore());
    }
    private static Colony colony(Habitat.Colony h) {
        return new Colony(Optional.ofNullable(h.host()).map(BlockPos::immutable),h.stores(),h.strength(),h.split());
    }
    private static <A,B> Map<BlockPos,B> copy(Map<BlockPos,A> entries,Function<A,B> convert) {
        var out=new LinkedHashMap<BlockPos,B>();
        entries.forEach((q,v)->out.put(q.immutable(),convert.apply(v)));
        return out;
    }
    public static Optional<Chunk> chunk(ServerLevel l,BlockPos at) {
        if (!readable(l,at)) return Optional.empty();
        var data=Patch.existing(Patch.loaded(l,at));
        var p=data==null?new Patch():data;
        var h=p.habitat;
        long now=l.getGameTime();
        var plants=new LinkedHashMap<BlockPos,Plant>();
        p.plants.forEach((q,v)->plants.put(q.immutable(),snapshot(l,q,v,h)));
        return Optional.of(new Chunk(at.getX()>>4,at.getZ()>>4,now,p.protectedArea,p.forestSurveyed,
                plants,copy(p.seeds,s->seeds(s,now)),copy(h.hives,EcosystemBridge::colony),
                copy(h.wood,w->new Deadwood(w.rot(),w.fungus(),w.stump())),
                copy(h.mulch,m->new Litter(m.mass(),m.rot(),m.visible(),m.natural())),
                copy(h.sediment,s->new Sediment(id(s.material()),s.distance(),s.next())),
                copy(h.covered,c->new CoveredPlant(id(c.lower().getBlock()),
                        Optional.ofNullable(c.upper()).map(s->id(s.getBlock())),c.managed())),h.frozen));
    }
    public static Optional<Seeds> seedsAt(ServerLevel l,BlockPos at) {
        if (!readable(l,at)) return Optional.empty();
        var p=Patch.existing(Patch.loaded(l,at));
        return p==null?Optional.empty():Optional.ofNullable(p.seeds.get(at)).map(s->seeds(s,l.getGameTime()));
    }
    public static List<Release> releases(ServerLevel l,BlockPos origin) {
        if (!ready(l) || l.isOutsideBuildHeight(origin) || !l.getWorldBorder().isWithinBounds(origin)) return List.of();
        return SeedJournal.of(l).history(l,origin);
    }
    public static Optional<Bees> bees(ServerLevel l,BlockPos at) {
        if (!readable(l,at)) return Optional.empty();
        var c=BeePopulation.census(l,at);
        return Optional.of(new Bees(BeePopulation.RANGE,c.flying(),c.inside(),c.nests(),c.otherNests(),c.otherInside()));
    }
    public static List<BlockPos> forage(ServerLevel l,BlockPos at) {
        return readable(l,at)?Wildlife.blossom(l,at).stream().map(BlockPos::immutable).toList():List.of();
    }
    public static Optional<Colony> colonyAt(ServerLevel l,BlockPos nest) {
        if (!readable(l,nest)) return Optional.empty();
        var h=Habitat.read(l,nest);
        return h==null?Optional.empty():Optional.ofNullable(h.hives.get(nest)).map(EcosystemBridge::colony);
    }
    public static Optional<Flow> flow(ServerLevel l,BlockPos at) {
        if (!readable(l,at)) return Optional.empty();
        var f=Waters.flow(l,at,false);
        return f==null?Optional.empty():Optional.of(new Flow(f.vector(),f.mean(),f.network(),f.unknown(),f.measured()));
    }

    public static boolean mayEdit(ServerLevel level,BlockPos at,HabitatEditEvent.Kind kind) {
        return writable(level,at) && TerraVita.allowed(level,at,Objects.requireNonNull(kind));
    }
    public static PlantingResult checkPlanting(ServerLevel l,BlockPos soil,ResourceLocation id) {
        if (!writable(l,soil)) return PlantingResult.UNAVAILABLE;
        var s=Rules.current().byId().get(id);
        return s==null?PlantingResult.UNKNOWN_SPECIES:Flora.checkPlanting(l,soil,s);
    }
    public static boolean plant(ServerLevel l,BlockPos soil,ResourceLocation id) {
        if (!writable(l,soil)) return false;
        var s=Rules.current().byId().get(id);
        return s!=null && Flora.plant(l,soil.immutable(),s);
    }
    public static boolean adoptTree(ServerLevel l,BlockPos root) {
        return writable(l,root) && ForestSurvey.inspect(l,root.immutable());
    }
    public static boolean release(ServerLevel l,BlockPos surface,ResourceLocation id,int count) {
        if (count<1 || count>128) throw new IllegalArgumentException("Expected 1..128 seeds");
        if (!writable(l,surface)) return false;
        var s=Rules.current().byId().get(id);
        return s!=null && Dispersal.marked(l,surface.immutable(),s,count);
    }
    private static Root editable(ServerLevel l,BlockPos at,HabitatEditEvent.Kind kind) {
        if (!writable(l,at)) return null;
        Root r=root(l,at);
        if (r==null || !r.plant.species().available() || r.patch.habitat.covered.containsKey(r.pos) ||
                !TerraVita.allowed(l,r.pos,kind) || !r.pos.equals(at) && !TerraVita.allowed(l,at,kind)) return null;
        return r;
    }
    public static boolean pollinate(ServerLevel l,BlockPos at) {
        var r=editable(l,at,GROW);
        if (r==null || !r.plant.blooming() || !r.plant.species().flowers(Waters.season(l))) return false;
        Wildlife.pollinate(l,r.pos,r.plant.species(),l.getGameTime());
        return true;
    }
    public static boolean changeHealth(ServerLevel l,BlockPos at,float disease,float beetles) {
        if (!Float.isFinite(disease) || !Float.isFinite(beetles) || Math.abs(disease)>1 || Math.abs(beetles)>1)
            throw new IllegalArgumentException("Expected finite health deltas in [-1, 1]");
        var r=editable(l,at,DECAY);
        if (r==null || beetles!=0 && !r.plant.woody()) return false;
        var v=Habitat.vital(l,r.pos);
        v.disease=SiteModel.clamp(v.disease+disease);
        v.beetles=SiteModel.clamp(v.beetles+beetles);
        Callbacks.emit(l,r.pos,HEALTH_CHANGED,r.plant.species(),1);
        return true;
    }
    public static boolean feedColony(ServerLevel l,BlockPos at,float food) {
        if (!Float.isFinite(food) || food<=0) throw new IllegalArgumentException("Expected positive finite food");
        if (!writable(l,at) || !TerraVita.allowed(l,at,NEST) || !l.getBlockState(at).is(Blocks.BEE_NEST)) return false;
        var h=Habitat.read(l,at);
        var c=h==null?null:h.hives.get(at);
        if (c==null) return false;
        float stores=Math.min(Rule.STORAGE.f(),c.stores()+food);
        if (stores<=c.stores()) return false;
        Habitat.edit(l,at).hives.put(at.immutable(),new Habitat.Colony(c.last(),stores,c.strength(),c.split(),c.host()));
        Callbacks.emit(l,at,FED,null,stores-c.stores());
        return true;
    }
}
