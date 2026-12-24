package dev.terravita;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Single calendar for phenology, weather integrations, the HUD and server commands. */
final class SeasonClock {
    private static final String[] PHASES={"ранняя весна","середина весны","поздняя весна",
            "раннее лето","середина лета","позднее лето","ранняя осень","середина осени",
            "поздняя осень","ранняя зима","середина зимы","поздняя зима"};
    record Reading(Waters.Season season, float progress, int ticks, int period, String sub, boolean external) {
        int dayLength() { return external ? Serene.dayLength() : 24000; }
        int day() { return ticks/dayLength()+1; }
        String date() {
            return PHASES[ticks/(period/12)]+" · "+day()+"/"+period/dayLength();
        }
        String description() {
            return (external?"Serene Seasons":"TerraVita")+" "+sub+" "+ticks+"/"+period+" · "+date();
        }
    }
    private static boolean installed,controlled;
    private static int step,observedDay,observedPhase;
    private static final int QUARTER=24*24000;

    static void reset() {
        installed=ModList.get().isLoaded("sereneseasons");
        controlled=false;
        observedDay=observedPhase=-1;
        step=0;
        SeasonalSnow.reset();
        SnowCover.reset();
    }

    // Runs before GlitchCore START, so the world, other season listeners and the HUD
    // all see the same phase throughout this server tick.
    static void before(LevelTickEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel l) || l.dimension()!=Level.OVERWORLD || !installed) return;
        boolean previous=controlled;
        controlled=TerraVita.active && !TerraVita.unverifiedClaims && TestMode.speed>1 && Serene.enabled(l);
        step=0;
        if (controlled) {
            if (!TerraVita.paused && l.tickRateManager().runsNormally() && Serene.running(l))
                step=TestMode.speed;
            Serene.advance(l,step,previous);
        } else if (previous) {
            // Give control back before the next native tick, including Better Days' fractional rate.
            SeasonSync.send(l,Serene.time(l),false);
        }
    }

    static boolean locked() { return controlled && step==0; }

    static void advance(ServerLevel l) {
        boolean external=installed && Serene.enabled(l);
        if (!external && TestMode.speed>1) {
            var saved=SeedJournal.of(l);
            saved.testTicks+=TestMode.speed-1;
            saved.setDirty();
        }
        var date=read(l);
        int phase=date.ticks()/(date.period()/12);
        if (observedDay!=date.day() || observedPhase!=phase) {
            observedDay=date.day();
            observedPhase=phase;
            EcosystemBridge.calendar(l).ifPresent(now->Callbacks.post(new dev.terravita.api.CalendarEvent(l,now)));
        }
        // A chunk can arrive after autumn or the calendar can jump. Reconcile
        // the foliage before the first pass over winter surfaces.
        SeasonalFoliage.tick(l);
        if (external) Serene.snow(l,Math.max(0,step-1));
    }

    static Reading read(ServerLevel l) {
        if (installed && Serene.enabled(l)) return Serene.read(l);
        int t=Math.floorMod(l.getGameTime()+SeedJournal.of(l).testTicks,4*QUARTER);
        Waters.Season season=Waters.Season.values()[t/QUARTER];
        return new Reading(season,(t%QUARTER)/(float)QUARTER,t,4*QUARTER,season.name(),false);
    }

    /** Optional dependency. No Serene classes are linked on a basic Dynamic Waters installation. */
    private static final class Serene {
        static boolean enabled(ServerLevel l) {
            return sereneseasons.init.ModConfig.seasons.isDimensionWhitelisted(l.dimension());
        }
        static boolean running(ServerLevel l) {
            return l.getGameRules().getBoolean(sereneseasons.api.SSGameRules.RULE_DOSEASONCYCLE) &&
                    (sereneseasons.init.ModConfig.seasons.progressSeasonWhileOffline ||
                            l.getServer().getPlayerList().getPlayerCount()>0);
        }
        static int time(ServerLevel l) {
            return sereneseasons.season.SeasonHandler.getSeasonSavedData(l).seasonCycleTicks;
        }
        static int dayLength() { return sereneseasons.season.SeasonTime.ZERO.getDayDuration(); }
        static Reading read(ServerLevel l) {
            var state=sereneseasons.api.season.SeasonHelper.getSeasonState(l);
            int t=state.getSeasonCycleTicks(), length=state.getSeasonDuration();
            return new Reading(Waters.Season.valueOf(state.getSeason().name()),(t%length)/(float)length,
                    t,state.getCycleDuration(),state.getSubSeason().name(),true);
        }
        static void advance(ServerLevel l,int stride,boolean previous) {
            // Consume the daylight delta once, including sleep and /time, without changing the sun.
            // The native START listener now sees a zero delta. /season still edits the same saved data.
            sereneseasons.season.SeasonHandler.lastDayTimes.put(l,l.getDayTime());
            var data=sereneseasons.season.SeasonHandler.getSeasonSavedData(l);
            var state=sereneseasons.season.SeasonTime.ZERO;
            int start=data.seasonCycleTicks, length=state.getSubSeasonDuration();
            if (!previous) sereneseasons.season.SeasonHandler.prevServerSeasonCycleTicks.put(l.dimension(),start);
            if (stride>0) {
                data.seasonCycleTicks=Math.floorMod((long)start+stride,state.getCycleDuration());
                data.setDirty();
            }
            int next=data.seasonCycleTicks;
            if (!previous || start/length!=next/length || (stride>0 && l.getGameTime()%20==0))
                sereneseasons.season.SeasonHandler.sendSeasonUpdate(l);
            SeasonSync.send(l,next,true);
            if (stride>1 && sereneseasons.init.ModConfig.seasons.changeWeatherFrequency)
                SeasonalSnow.advanceRain(l,stride-1);
        }
        static void snow(ServerLevel l,int extra) {
            var config=sereneseasons.init.ModConfig.seasons;
            if (!config.generateSnowAndIce || l.players().isEmpty()) return;
            var phase=sereneseasons.api.season.SeasonHelper.getSeasonState(l).getSubSeason();
            var properties=config.getSeasonProperties(phase);
            SnowCover.tick(l,phase.getSeason()==sereneseasons.api.season.Season.WINTER,
                    config.changeWeatherFrequency && properties.canRain(),dayLength());
            if (extra>0) SeasonalSnow.tick(l,extra,properties.meltRolls()*properties.meltChance()/100f);
        }
    }
}
