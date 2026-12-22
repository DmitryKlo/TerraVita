package dev.terravita;

import com.mojang.logging.LogUtils;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import sereneseasons.season.SeasonHooks;
import static dev.terravita.Check.check;
import static dev.terravita.BiomeCheck.set;

/** Disposable dedicated server only. Run after ecocheck with the same loaded chunks and forest biome. */
@EventBusSubscriber(modid="terravita")
public final class SeasonCheck {
    private static final Set<String> phases=new HashSet<>();
    private static int turn=-1,start,expected,steps,year;
    private static long sun;
    private static boolean pending;

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) {
        if (!ModList.get().isLoaded("sereneseasons")) return;
        event.getDispatcher().register(Commands.literal("seasoncheck").requires(s->s.hasPermission(4))
                .executes(c->{
                    if (!c.getSource().getServer().isDedicatedServer() ||
                            c.getSource().getServer().getPlayerCount()!=0 || turn!=-1) return 0;
                    turn=0;
                    pending=false;
                    return 1;
                }));
    }

    @SubscribeEvent
    static void before(ServerTickEvent.Pre e) {
        if (turn<0) return;
        var l=e.getServer().overworld();
        try {
            if (turn==0) {
                Check.checks=0;
                phases.clear();
                check(SeasonClock.read(l).external(),"native calendar required");
                check(sereneseasons.init.ModConfig.seasons.progressSeasonWhileOffline,"offline progression required");
                l.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,e.getServer());
                l.getGameRules().getRule(sereneseasons.api.SSGameRules.RULE_DOSEASONCYCLE).set(true,e.getServer());
                verifyCalendar(l);
                verifyGround(l);
                WinterCheck.run(l);
                year=SeasonClock.read(l).period();
                check(year%256==0,"test year must be divisible by 256");
                steps=year/256;
                start=SeasonClock.read(l).ticks();
                change(256);
            }
            int j=turn-steps;
            switch (j) {
                case 0 -> {
                    check(SeasonClock.read(l).ticks()==start && phases.size()==12,"twelve phases and wrap");
                    change(2);
                }
                case 17 -> change(17);
                case 37 -> change(127);
                case 59 -> change(256);
                case 65 -> TerraVita.paused=true;
                case 105 -> TerraVita.paused=false;
                case 120 -> l.getGameRules().getRule(sereneseasons.api.SSGameRules.RULE_DOSEASONCYCLE).set(false,e.getServer());
                case 175 -> l.getGameRules().getRule(sereneseasons.api.SSGameRules.RULE_DOSEASONCYCLE).set(true,e.getServer());
                case 195 -> change(1);
                case 220 -> change(256);
                case 260 -> {
                    change(1);
                    LogUtils.getLogger().info("SEASON_PASS ticks={} phases={} checks={} period={}",turn,phases.size(),Check.checks,year);
                    turn=-1;
                    return;
                }
            }
            if (turn==10 || j==7 || j==122 || j==99 || j==234) l.setDayTime(6000);
            if (turn==200 || j==8 || j==124 || j==101 || j==237) l.setDayTime(19000);
            sun=l.getDayTime();
            boolean advances=TestMode.speed>1 && !TerraVita.paused &&
                    l.getGameRules().getBoolean(sereneseasons.api.SSGameRules.RULE_DOSEASONCYCLE);
            expected=Math.floorMod(SeasonClock.read(l).ticks()+(advances?TestMode.speed:0),year);
            pending=true;
        } catch (Throwable error) { fail(error); }
    }

    @SubscribeEvent
    static void after(ServerTickEvent.Post e) {
        if (!pending || turn<0) return;
        try {
            var l=e.getServer().overworld();
            var date=SeasonClock.read(l);
            var actual=sereneseasons.api.season.SeasonHelper.getSeasonState(l);
            check(date.ticks()==expected && actual.getSeasonCycleTicks()==expected,
                    "target "+expected+" received "+date.ticks());
            check(date.day()==actual.getDay()+1 && date.sub().equals(actual.getSubSeason().name()),"day and phase");
            check(Waters.season(l)==Waters.realSeason(l),"Dynamic Waters season");
            check(l.getDayTime()==sun,"daylight remains independent");
            if (turn<steps) phases.add(date.sub());
            pending=false;
            turn++;
        } catch (Throwable error) { fail(error); }
    }

    private static void change(int speed) { check(TestMode.configure(speed,false),"speed "+speed); }

    private static void fail(Throwable e) {
        LogUtils.getLogger().error("SEASON_FAIL turn="+turn+" checks="+Check.checks,e);
        turn=-1;
        pending=false;
    }

    private static void verifyCalendar(ServerLevel l) {
        var data=sereneseasons.season.SeasonHandler.getSeasonSavedData(l);
        var registry=l.registryAccess().registryOrThrow(Registries.BIOME);
        int length=sereneseasons.season.SeasonTime.ZERO.getSubSeasonDuration();
        var site=new BlockPos(13,300,13);
        for (var key:java.util.List.of(Biomes.FROZEN_PEAKS,
                Biomes.JAGGED_PEAKS,Biomes.STONY_PEAKS,Biomes.SNOWY_SLOPES))
            check(SnowCalendar.natural(l,registry.getHolderOrThrow(key),site),"exception "+key);
        for (var key:java.util.List.of(Biomes.SNOWY_PLAINS,Biomes.SNOWY_TAIGA,Biomes.STONY_SHORE,
                Biomes.FROZEN_RIVER,Biomes.SNOWY_BEACH,Biomes.DESERT,Biomes.JUNGLE,Biomes.SAVANNA,
                Biomes.GROVE,Biomes.MEADOW,Biomes.CHERRY_GROVE,Biomes.SWAMP,Biomes.FOREST))
            check(!SnowCalendar.natural(l,registry.getHolderOrThrow(key),site),"ordinary "+key);
        for (var key:java.util.List.of(Biomes.FROZEN_OCEAN,Biomes.DEEP_FROZEN_OCEAN)) {
            var ocean=registry.getHolderOrThrow(key);
            for (var block:java.util.List.of(Blocks.GRAVEL,Blocks.GRASS_BLOCK,Blocks.PACKED_ICE,Blocks.BLUE_ICE,
                    Blocks.SNOW_BLOCK,Blocks.OAK_PLANKS)) {
                set(l,site,block);
                set(l,site.above(),Blocks.SNOW);
                boolean iceberg=block==Blocks.PACKED_ICE || block==Blocks.BLUE_ICE || block==Blocks.SNOW_BLOCK;
                check(SnowCalendar.natural(l,ocean,site.above())==iceberg,"iceberg surface "+block);
                check(SnowCalendar.natural(l,ocean,site.above(10))==iceberg,"snowfall above iceberg "+block);
                data.seasonCycleTicks=0;
                check(SeasonHooks.coldEnoughToSnowSeasonal(l,ocean,site)==
                        (iceberg && SeasonHooks.getBiomeTemperature(l,ocean,site)<0.15f),"thermal exception "+block);
                set(l,site.above(),Blocks.AIR);
            }
        }
        set(l,site,Blocks.GRAVEL);
        var biomes=registry.holders().filter(h->h.is(BiomeTags.IS_OVERWORLD)).toList();
        var natural=new java.util.TreeSet<String>();
        for (var biome:biomes) {
            boolean exception=SnowCalendar.natural(l,biome,site);
            if (exception) natural.add(biome.key().location().toString());
            check(SnowCalendar.managed(l,biome,site)!=exception,"scope "+biome.key());
            for (int i=0;i<12;i++) for (int edge:new int[]{0,length-1}) {
                data.seasonCycleTicks=i*length+edge;
                boolean winter=i>=9;
                for (int y:new int[]{63,89,299}) {
                    var at=new BlockPos(13,y,13);
                    boolean snow=SeasonHooks.getPrecipitationAtSeasonal(l,biome,at)==Biome.Precipitation.SNOW;
                    boolean cold=exception?SeasonHooks.getBiomeTemperature(l,biome,at)<0.15f:winter;
                    check(SeasonHooks.coldEnoughToSnowSeasonal(l,biome,at)==cold,"threshold "+biome.key()+" "+i);
                    check(snow==(exception?cold && SeasonHooks.hasPrecipitationSeasonal(l,biome):winter),
                            "precipitation "+biome.key()+" "+i+" "+edge+" "+y);
                }
            }
        }
        set(l,site,Blocks.AIR);
        LogUtils.getLogger().info("SNOW_CALENDAR biomes={} natural={} phases=12 edges=2 heights=3",biomes.size(),natural);
    }

    private static void verifyGround(ServerLevel l) {
        var data=sereneseasons.season.SeasonHandler.getSeasonSavedData(l);
        var t=sereneseasons.season.SeasonTime.ZERO;
        var at=new BlockPos(13,299,13);
        var chunk=Patch.loaded(l,at);
        var patch=Patch.edit(chunk);
        var rules=l.getGameRules();
        var weather=(ServerLevelData)l.getLevelData();
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(true,l.getServer());
        weather.setRainTime(500);
        weather.setClearWeatherTime(1000);
        SeasonalSnow.advanceRain(l,255);
        check(weather.getRainTime()==500 && weather.getClearWeatherTime()==1000,"forced clear");
        weather.setClearWeatherTime(0);
        SeasonalSnow.advanceRain(l,255);
        check(weather.getRainTime()==245,"rain delta");
        SeasonalSnow.advanceRain(l,255);
        check(weather.getRainTime()==1,"native weather transition");
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false,l.getServer());
        weather.setRainTime(500);
        SeasonalSnow.advanceRain(l,255);
        check(weather.getRainTime()==500,"weather rule");
        data.seasonCycleTicks=10*t.getSubSeasonDuration();
        set(l,at.below(),Blocks.GRASS_BLOCK);
        set(l,at,Blocks.AIR);
        check(SeasonHooks.getPrecipitationAtTickIceAndSnowHook(l,l.getBiome(at).value(),at)==Biome.Precipitation.SNOW,
                "server precipitation in winter");
        check(SeasonHooks.shouldFreezeWarmEnoughToRainHook(l.getBiome(at).value(),at,l)==
                (SeasonHooks.getBiomeTemperature(l,l.getBiome(at),at)>=0.15f),"water retains thermal threshold");
        // Simulate an overhanging crown whose chunk arrived after autumn.
        var root=at.east(3);
        var home=Patch.edit(Patch.loaded(l,root));
        set(l,at.below(),Blocks.STONE);
        set(l,root,Blocks.OAK_LOG);
        set(l,at,Blocks.OAK_LEAVES);
        var oak=Branching.OAK.individual(204,true);
        oak.leaves.add(at);
        var plant=new Patch.Plant(Species.OAK,0,0,0,0,Flora.DAY,java.util.List.of(root),oak);
        home.owners.put(root,root.asLong());
        home.plants.put(root,plant);
        patch.owners.put(at,root.asLong());
        check(SeasonalFoliage.pending(l,patch,at) && !SeasonalSnow.sample(l,chunk,patch,13,13,true,false,1)
                && l.getBlockState(at.above()).isAir(),"no snow on late deciduous canopy");
        Canopy.cycle(l,root,plant,SeasonClock.read(l));
        check(oak.liveLeaves()==0 && l.getBlockState(at).isAir(),"winter catch-up across chunk boundary");
        home.plants.remove(root);
        set(l,root,Blocks.AIR);
        set(l,at.below(),Blocks.GRASS_BLOCK);
        set(l,at,Blocks.AIR);
        check(!SeasonalSnow.sample(l,chunk,patch,13,13,true,false,0),"no precipitation");
        patch.protectedArea=true;
        check(!SeasonalSnow.sample(l,chunk,patch,13,13,true,false,1),"protect land");
        patch.protectedArea=false;
        patch.habitat.placed.add(at.below());
        check(!SeasonalSnow.sample(l,chunk,patch,13,13,true,false,1),"protect player build");
        patch.habitat.placed.remove(at.below());
        check(SeasonalSnow.sample(l,chunk,patch,13,13,true,false,1) && chunk.getBlockState(at).is(Blocks.SNOW),"winter snow");
        check(!SeasonalSnow.sample(l,chunk,patch,13,13,true,true,1),"layer cap and no winter thaw");
        data.seasonCycleTicks=4*t.getSubSeasonDuration();
        check(SeasonHooks.getPrecipitationAtTickIceAndSnowHook(l,l.getBiome(at).value(),at)!=Biome.Precipitation.SNOW,
                "server precipitation outside winter");
        patch.habitat.placed.add(at);
        check(!SeasonalSnow.sample(l,chunk,patch,13,13,false,true,0),"protect player snow");
        patch.habitat.placed.remove(at);
        check(SeasonalSnow.sample(l,chunk,patch,13,13,false,true,0) && chunk.getBlockState(at).isAir(),"thaw");
        check(!SeasonalSnow.sample(l,chunk,patch,13,13,true,true,1),"no summer snow");
        set(l,at,Blocks.SNOW);
        set(l,at.above(3),Blocks.OAK_LEAVES);
        check(SeasonalSnow.sample(l,chunk,patch,13,13,false,true,0) && chunk.getBlockState(at).isAir(),"under canopy thaw");
        set(l,at.above(3),Blocks.AIR);
        set(l,at.below(2),Blocks.WATER);
        set(l,at.below(),Blocks.ICE);
        check(SeasonalSnow.sample(l,chunk,patch,13,13,false,true,0) && chunk.getBlockState(at.below()).is(Blocks.WATER),"ice thaw");
        set(l,at.below(2),Blocks.STONE);
        set(l,at.below(),Blocks.GRASS_BLOCK);
        data.seasonCycleTicks=t.getCycleDuration()-1;
        data.setDirty();
    }
}
