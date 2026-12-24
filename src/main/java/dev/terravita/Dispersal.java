package dev.terravita;

import static dev.terravita.api.EcologyEvent.Kind.*;
import dev.terravita.api.PlantingEvent;
import dev.terravita.api.TerraVitaApi.PlantingResult;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

final class Dispersal {
    static long released, germinated, lost, settled, moved;
    static void reset() { released=germinated=lost=settled=moved=0; }

    static BlockPos ground(ServerLevel level,int x,int z) {
        LevelChunk chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
        if (chunk==null) return null;
        int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x&15,z&15);
        BlockPos at=new BlockPos(x,y,z);
        if (Patch.loaded(level,at)==null || Soils.ground(chunk.getBlockState(at))==null
                || chunk.getBlockState(at).is(Blocks.FARMLAND) || !level.getBlockState(at.above()).isAir()) return null;
        return at;
    }

    static void release(ServerLevel level,BlockPos parent,Species s) {
        if (!Rule.REPRODUCE.on() || !s.plantable() ||
                (s.profile().seeds()<1 && level.random.nextDouble()>=s.profile().seeds())) return;
        Soils.Shore shore=Soils.shore(level,parent);
        if (shore.water()!=null && s.traits().vector()==Species.Vector.STREAM)
            offer(level,shore.water(),s,parent.asLong(),s.tree()?Rule.STREAM_TREE.i():Rule.STREAM_HERB.i(),false);
        for (int i=0;i<Rule.SEED_ATTEMPTS.i();i++) {
            int radius=switch(s.traits().vector()) {
                case WIND->s.tree()?16:9;
                case ANIMAL->s.tree()?5:3;
                case STREAM->s.tree()?9:4;
                case LOCAL->3;
            };
            int x=parent.getX()+level.random.nextIntBetweenInclusive(-radius,radius);
            int z=parent.getZ()+level.random.nextIntBetweenInclusive(-radius,radius);
            BlockPos landing=ground(level,x,z);
            if (landing!=null && Math.abs(landing.getY()-parent.getY())<5)
                offer(level,landing,s,parent.asLong(),1,true);
        }
    }

    static boolean marked(ServerLevel level,BlockPos pos,Species s,int count) {
        return offer(level,pos,s,pos.asLong(),count,false,true);
    }

    static boolean offer(ServerLevel level,BlockPos pos,Species s,long origin,int count,boolean ashore) {
        return offer(level,pos,s,origin,count,ashore,false);
    }

    private static boolean offer(ServerLevel level,BlockPos pos,Species s,long origin,int count,boolean ashore,boolean marked) {
        if (count<1 || count>128 || !s.plantable() || (!ashore && !Waters.open(level,pos))) return false;
        long now=level.getGameTime();
        Patch.Seeds lot=new Patch.Seeds(s,origin,now,count,now+(ashore?1200:20),ashore);
        if (!deposit(level,pos,lot)) return false;
        if (marked) SeedJournal.of(level).mark(pos,Patch.existing(Patch.loaded(level,pos)).seeds.get(pos),count);
        released+=count;
        Callbacks.emit(level,pos,SEEDS_RELEASED,s,count);
        return true;
    }

    private static boolean deposit(ServerLevel level,BlockPos pos,Patch.Seeds lot) {
        LevelChunk chunk=Patch.loaded(level,pos);
        if (chunk==null || !TerraVita.allowed(level,pos,dev.terravita.api.HabitatEditEvent.Kind.GROW)) return false;
        Patch p=Patch.existing(chunk);
        if (p!=null) {
            Patch.Seeds old=p.seeds.get(pos);
            if (old!=null) {
                if (old.origin()!=lot.origin() || old.born()!=lot.born() || old.species()!=lot.species()
                        || old.ashore()!=lot.ashore() || old.count()+lot.count()>128) return false;
                lot=new Patch.Seeds(lot.species(),lot.origin(),lot.born(),lot.count()+old.count(),
                        Math.max(lot.next(),old.next()),lot.ashore(),Math.max(lot.accelerated(),old.accelerated()));
            } else if (p.seeds.size()>=Rule.SEED_CAP.i()) return false;
        }
        Patch.edit(chunk).seeds.put(pos.immutable(),lot);
        return true;
    }

    private record Route(BlockPos to,double weight) {}

    static void drift(ServerLevel level,BlockPos at,Patch.Seeds lot) {
        long now=level.getGameTime();
        if (now<lot.next()) return;
        LevelChunk chunk=Patch.loaded(level,at);
        if (chunk==null || chunk.getData(Patch.TYPE).seeds.get(at)!=lot) return;
        if (!lot.species().available() || !TerraVita.allowed(level,at,dev.terravita.api.HabitatEditEvent.Kind.GROW)) return;
        if (lot.age(now)>Flora.DAY*Rule.SEED_DAYS.i()) {
            SeedJournal.of(level).finish(lot,at,0);
            lost+=lot.count();
            Patch.edit(chunk).seeds.remove(at);
            return;
        }
        if (lot.ashore()) {
            if ((Waters.season(level)!=Waters.Season.WINTER || lot.species().form==Species.Form.FROSTED_GRASS)
                    && Flora.plant(level,at,lot.species(),PlantingEvent.Cause.GERMINATION)) {
                SeedJournal.of(level).finish(lot,at,1);
                germinated++;
                lost+=lot.count()-1;
                Patch.edit(chunk).seeds.remove(at);
                Callbacks.emit(level,at,GERMINATED,lot.species(),1);
            } else retry(chunk,at,lot,lot.count(),now+1200);
            return;
        }
        // The physical passage takes precedence over the last known current.
        Waters.Flow flow=Waters.flow(level,at,false);
        if (flow==null || (flow.unknown() && flow.pace()<1e-5 && lot.age(now)<600)) return;
        List<Route> routes=new ArrayList<>();
        List<BlockPos> banks=new ArrayList<>();
        double sum=0;
        for (Direction d:Direction.Plane.HORIZONTAL) {
            BlockPos next=at.relative(d);
            if (Patch.loaded(level,next)==null) return;
            BlockPos passage=Waters.step(level,at,d);
            if (passage!=null) {
                double along=flow.vector().x*d.getStepX()+flow.vector().z*d.getStepZ();
                if (along>1e-5) {
                    sum+=along;
                    routes.add(new Route(passage,along));
                }
            } else {
                for (int reach=1;reach<=2;reach++) {
                    BlockPos q=at.relative(d,reach);
                    BlockPos land=ground(level,q.getX(),q.getZ());
                    if (land==null || Math.abs(at.getY()-land.getY())>1) break;
                    if (lot.species().tree() && Soils.ground(level.getBlockState(land)).drainage()>.85) continue;
                    banks.add(land);
                    break;
                }
            }
        }
        int left=lot.count();
        if (!banks.isEmpty() && level.random.nextDouble()<.65/(1+flow.mean()*6)) {
            BlockPos bank=banks.get(level.random.nextInt(banks.size()));
            if (deposit(level,bank,new Patch.Seeds(lot.species(),lot.origin(),lot.born(),1,now+1200,true,lot.accelerated()))) {
                SeedJournal.of(level).transfer(lot,at,bank,1);
                left--;
                settled++;
            }
        }
        if (left>0 && sum>0) {
            // Systematic sampling splits an integer lot without rounding losses.
            int before=left, assigned=0;
            double offset=level.random.nextDouble(), cumulative=0;
            for (Route route:routes) {
                cumulative+=route.weight();
                int bound=Math.min(before,(int)Math.floor(before*cumulative/sum+offset));
                int part=bound-assigned;
                assigned=bound;
                long delay=Math.clamp((long)(42/flow.pace()),20,800);
                if (part>0 && deposit(level,route.to(),new Patch.Seeds(lot.species(),lot.origin(),
                        lot.born(),part,now+delay,false,lot.accelerated()))) {
                    SeedJournal.of(level).transfer(lot,at,route.to(),part);
                    left-=part;
                    moved+=part;
                }
            }
        }
        if (left==0) Patch.edit(chunk).seeds.remove(at);
        else retry(chunk,at,lot,left,now+100);
    }

    private static void retry(LevelChunk chunk,BlockPos at,Patch.Seeds lot,int count,long next) {
        Patch.edit(chunk).seeds.put(at,new Patch.Seeds(lot.species(),lot.origin(),lot.born(),count,next,lot.ashore(),lot.accelerated()));
    }

    // A small seed rain colonises bare ground, including existing worlds.
    static void pioneer(ServerLevel level,LevelChunk chunk) {
        int x=chunk.getPos().getMinBlockX()+level.random.nextInt(16);
        int z=chunk.getPos().getMinBlockZ()+level.random.nextInt(16);
        BlockPos soil=ground(level,x,z);
        if (soil==null || !Waters.margin(level,soil,6) ||
                level.getBrightness(net.minecraft.world.level.LightLayer.SKY,soil.above())<5) return;
        var habitat=Soils.habitat(level,soil).orElse(null);
        if (habitat==null) return;
        var reading=habitat.soil();
        var season=Waters.season(level);
        boolean wantsTree=level.random.nextFloat()<.18f+.32f*habitat.succession();
        var biome=level.getBiome(soil);
        var neighbours=new HashSet<Species>();
        if (wantsTree) Habitat.visit(level,soil,24,(root,p)->{
            if (p.woody()) neighbours.add(p.species());
        });
        List<Species> choices=new ArrayList<>();
        for (Species s:Species.all()) {
            if (s.tree()!=wantsTree || !s.accepts(level,soil) || !s.profile().pioneer() || (season==Waters.Season.WINTER && s.form!=Species.Form.FROSTED_GRASS)) continue;
            if (s.site(level,soil,reading)!=PlantingResult.READY || habitat.temperature()<s.traits().low()
                    || habitat.temperature()>s.traits().high()) continue;
            if (!s.tree() && s.light()>=9 && habitat.canopy()>.5) continue;
            if (s.tree() && !neighbours.contains(s)) {
                boolean nativeClimate=switch(s.form) {
                    case ACACIA -> biome.is(BiomeTags.IS_SAVANNA);
                    case JUNGLE -> biome.is(BiomeTags.IS_JUNGLE);
                    case MANGROVE -> biome.is(Biomes.MANGROVE_SWAMP);
                    case CYPRESS -> biome.is(Biomes.SWAMP) || biome.is(Biomes.MANGROVE_SWAMP) || biome.is(BiomeTags.IS_RIVER);
                    case SPRUCE, CEDAR -> biome.is(BiomeTags.IS_TAIGA) || biome.is(BiomeTags.IS_MOUNTAIN)
                            || biome.value().getBaseTemperature()<.53;
                    case CHERRY, PALE_CHERRY -> biome.is(Biomes.CHERRY_GROVE) || biome.is(BiomeTags.IS_MOUNTAIN);
                    default -> true;
                };
                if (!nativeClimate) continue;
            }
            if (habitat.succession()<.25 && (s.form==Species.Form.CLOVER || s.form==Species.Form.SEDGE || s.form==Species.Form.ALDER))
                for (int i=0;i<3;i++) choices.add(s);
            if (habitat.succession()>.45 && (s.form==Species.Form.MAPLE || s.form==Species.Form.CEDAR || s.form==Species.Form.IVY))
                for (int i=0;i<5;i++) choices.add(s);
            if ((s.form==Species.Form.WILLOW || s.form==Species.Form.ALDER || s.form==Species.Form.SEDGE)
                    && reading.heightAboveWater()==Integer.MAX_VALUE) continue;
            choices.add(s);
            if (neighbours.contains(s)) for (int i=0;i<4;i++) choices.add(s);
            // Fresh banks favour pioneers, established humus favours a second canopy.
            if (s.form==Species.Form.WILLOW && reading.moisture()>.68) choices.add(s);
            if ((s.form==Species.Form.MAPLE || s.form==Species.Form.RED_MAPLE) && reading.organicMatter()>.52) {
                choices.add(s);
                choices.add(s);
            }
        }
        if (!choices.isEmpty()) Flora.plant(level,soil,choices.get(level.random.nextInt(choices.size())),PlantingEvent.Cause.PIONEER);
    }
}
