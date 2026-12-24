package dev.terravita;

import dev.terravita.api.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@Mod("terravita")
public final class TerraVita {
    static final LinkedHashSet<Long> loaded=new LinkedHashSet<>();
    static final Map<Long,Long> discovery=new HashMap<>();
    static boolean paused, active, beesOnly;
    static boolean unverifiedClaims;
    static long inspected, maxQueue;
    static final long[] costs=new long[1200];
    static int ticks;

    public TerraVita(IEventBus bus) {
        Patch.TYPES.register(bus);
        ForestBlocks.register(bus);
        bus.addListener(SeasonSync::register);
        var events=NeoForge.EVENT_BUS;
        events.addListener(this::starting);
        events.addListener(Rules::sync);
        events.addListener(this::stopped);
        events.addListener(this::load);
        events.addListener(this::unload);
        events.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,SeasonClock::before);
        events.addListener(this::tick);
        events.addListener(this::interact);
        events.addListener(CommandsTV::register);
        events.addListener(Ecology::join);
        events.addListener(Ecology::placement);
        events.addListener(Ecology::placed);
        events.addListener(Ecology::beforeCut);
        events.addListener(Ecology::drops);
        events.addListener(Wildlife::animalTick);
    }
    private void starting(ServerAboutToStartEvent event) {
        loaded.clear(); discovery.clear(); Waters.reset(); Dispersal.reset();
        SeasonalFoliage.reset();
        WinterCover.reset();
        inspected=maxQueue=ticks=0;
        paused=false;
        Rules.start(event.getServer());
        Ecology.start(event.getServer());
        TestMode.start(event.getServer());
        NaturalTrees.reset(event.getServer());
        unverifiedClaims=Integrations.start(event.getServer());
    }
    private void stopped(ServerStoppedEvent event) {
        active=beesOnly=false;
        NaturalTrees.reset(null);
        Integrations.reset();
        Rules.stop();
        loaded.clear(); discovery.clear(); Waters.reset();
        SeasonalFoliage.reset();
        WinterCover.reset();
    }
    private void load(ChunkEvent.Load event) {
        if (active && event.getLevel() instanceof ServerLevel s && s.dimension()==Level.OVERWORLD
                && event.getChunk() instanceof LevelChunk chunk) {
            long key=event.getChunk().getPos().toLong();
            loaded.add(key);
            SeasonalFoliage.load(key);
            WinterCover.load(chunk);
        }
    }
    private void unload(ChunkEvent.Unload event) {
        if (active && event.getLevel() instanceof ServerLevel s && s.dimension()==Level.OVERWORLD
                && event.getChunk() instanceof LevelChunk) {
            long key=event.getChunk().getPos().toLong();
            loaded.remove(key);
            discovery.remove(key);
            NaturalTrees.forget(key);
            TestMode.forget(key);
            SnowCover.forget(key);
            SeasonalFoliage.forget(key);
        }
    }

    public static void replaced(LevelChunk chunk,BlockPos pos,BlockState before,BlockState after) {
        if (!active || !(chunk.getLevel() instanceof ServerLevel s) || s.dimension()!=Level.OVERWORLD ||
                !s.getServer().isSameThread()) return;
        Patch patch=Patch.existing(chunk);
        if (before.is(Blocks.SNOW)) WinterCover.removed(chunk,patch,pos);
        if (before.is(Blocks.WATER) && before.getFluidState().isSource() && after.is(Blocks.ICE) &&
                (patch==null || !patch.protectedArea && !patch.habitat.placed.contains(pos)))
            Patch.edit(chunk).habitat.frozen.add(pos.immutable());
        if (patch!=null) {
            Habitat h=patch.habitat;
            boolean dirty=patch.owners.remove(pos)!=null;
            if (before.is(Blocks.ICE)) dirty|=h.frozen.remove(pos);
            dirty|=h.wood.remove(pos)!=null;
            var litter=h.mulch.get(pos);
            if (litter!=null && litter.visible()) { h.mulch.remove(pos); dirty=true; }
            dirty|=h.hives.remove(pos)!=null;
            dirty|=h.placed.remove(pos);
            if (dirty) chunk.setUnsaved(true);
        }
    }

    static boolean allowed(ServerLevel level,BlockPos pos,HabitatEditEvent.Kind change) {
        if (!active || unverifiedClaims || level.dimension()!=Level.OVERWORLD) return false;
        LevelChunk chunk=Patch.loaded(level,pos);
        if (chunk==null) return false;
        Patch data=Patch.existing(chunk);
        return (data==null || !data.protectedArea) && Integrations.allowed(level,pos,change) &&
                !Callbacks.post(new HabitatEditEvent(level,pos,change)).isCanceled();
    }

    private void interact(PlayerInteractEvent.RightClickBlock e) {
        if (!active || !e.getEntity().isShiftKeyDown() || e.getHand()!=InteractionHand.MAIN_HAND ||
                e.getFace()!=Direction.UP || !(e.getLevel() instanceof ServerLevel level)
                || level.dimension()!=Level.OVERWORLD) return;
        if (!(e.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos=e.getPos();
        if (e.getItemStack().is(Items.STICK)) {
            player.displayClientMessage(Component.literal(CommandsTV.describe(level,pos,false)),false);
        } else {
            Species species=Species.fromItem(e.getItemStack());
            if (species==null || !player.mayBuild() || !level.mayInteract(player,pos) || paused) return;
            if (Flora.plant(level,pos,species)) {
                if (!player.isCreative()) e.getItemStack().shrink(1);
                player.displayClientMessage(Component.literal("TerraVita · "+species.id()),true);
            } else {
                player.displayClientMessage(Component.literal("Для "+species.id()+" нужны подходящая почва и свободное место"),true);
            }
        }
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.SUCCESS);
    }

    private void tick(LevelTickEvent.Post event) {
        if (!active || !(event.getLevel() instanceof ServerLevel level) || level.dimension()!=Level.OVERWORLD ||
                unverifiedClaims || !level.tickRateManager().runsNormally()) return;
        if (paused) { TestMode.showDate(level); return; }
        long start=System.nanoTime(), now=level.getGameTime();
        Waters.budget();
        Canopy.particles=0;
        NaturalTrees.beginTick();
        TestMode.begin(level);
        SeasonClock.advance(level);
        WinterCover.tick(level);
        Ecology.global(level,now);
        TestMode.nearby(level,now,start);
        int scanned=Math.min(loaded.size(),TestMode.speed>1?96:48), work=0;
        maxQueue=Math.max(maxQueue,loaded.size());
        for (int i=0; i<scanned && work<(TestMode.speed>1?Rule.FAST_VISITS.i():Rule.VISITS.i()) && !loaded.isEmpty(); i++) {
            long key=loaded.removeFirst();
            loaded.add(key);
            if (visit(level,key,now)) work++;
            if (System.nanoTime()-start>(TestMode.speed>1?10_000_000:1_500_000)) break;
        }
        TestMode.report(level,now);
        costs[Math.floorMod(ticks++,costs.length)]=System.nanoTime()-start;
    }

    static boolean visit(ServerLevel level,long key,long now) {
            if (!level.getChunkSource().isPositionTicking(key)) { TestMode.forget(key); return false; }
            boolean work=false;
            LevelChunk chunk=level.getChunkSource().getChunkNow((int)key,(int)(key>>32));
            if (chunk==null) return false;
            Patch p=Patch.existing(chunk);
            if (p!=null && p.protectedArea) { TestMode.forget(key); return false; }
            if (Rule.NATURAL.on() && (p==null || !p.forestSurveyed)) {
                NaturalTrees.visit(level,chunk,p,key);
                p=Patch.existing(chunk);
            }
            if (!TestMode.prepare(key,chunk,p,now)) return false;
            if (p!=null && p.nextPass<=now && (!p.plants.isEmpty() || !p.seeds.isEmpty()
                    || !p.habitat.wood.isEmpty() || !p.habitat.mulch.isEmpty() || !p.habitat.hives.isEmpty() || !p.habitat.sediment.isEmpty())) {
                p.nextPass=now+20;
                process(level,p,now);
                work=true;
            }
            if (now>=discovery.getOrDefault(key,0L)) {
                long next=now+3000+level.random.nextInt(6000);
                if (!discovery.containsKey(key)) {
                    discovery.put(key,now+level.random.nextInt(2400)+1L);
                } else {
                    discovery.put(key,next);
                    if (Rule.EROSION.on()) Riverbed.survey(level,chunk,now);
                    if (Rule.PIONEERS.on() && (p==null || p.nextWild<=now) && (p==null || p.plants.size()<Rule.MAX_PLANTS.i())) {
                        Dispersal.pioneer(level,chunk);
                        Patch after=Patch.existing(chunk);
                        if (after!=null) after.nextWild=next;
                        work=true;
                    }
                }
            }
            return work;
    }

    static void process(ServerLevel level,Patch p,long now) {
        inspected++;
        Ecology.step(level,p,now);
        int n=p.plants.size();
        if (n>0) {
            var roots=new ArrayList<>(p.plants.keySet());
            for (int j=0;j<Math.min(n,TestMode.speed>1?4:2);j++) {
                BlockPos pos=roots.get(Math.floorMod(p.cursor++,n));
                var plant=p.plants.get(pos);
                if (plant!=null) Flora.grow(level,pos,plant);
            }
        }
        int handled=0;
        var lots=new ArrayList<>(p.seeds.keySet());
        for (int i=0;i<lots.size();i++) {
            BlockPos pos=lots.get(Math.floorMod(p.driftCursor++,lots.size()));
            Patch.Seeds lot=p.seeds.get(pos);
            if (lot!=null && lot.next()<=now) {
                Dispersal.drift(level,pos,lot);
                if (++handled>=4) break;
            }
        }
    }
}
