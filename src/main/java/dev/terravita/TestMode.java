package dev.terravita;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import com.mojang.logging.LogUtils;

/** World-local test clock. The Minecraft clock, player and mob AI keep their usual cadence. */
final class TestMode {
    static final int MAX=256;
    static int speed=1;
    static boolean hud=true;
    private static Path settings, csv;
    private static final Properties conf=new Properties();
    private static final Map<Long,Long> seen=new HashMap<>();
    private static final Map<UUID,Counts> observers=new HashMap<>();
    private static final Counts all=new Counts();
    private static final String[] SEASONS={"весна","лето","осень","зима","без сезонов"};
    private static long elapsed,turn;
    private static int cursor,particles;
    private static boolean writeFailed;
    private static int shownDay,shownSpeed;
    private static boolean shownLock;
    private static final class Counts {
        long newPlants,stages,deaths,trees;
        String last="—";
        void add(BlockPos pos,int kind,Species species) {
            if (kind==0) newPlants++;
            else if (kind==1) stages++;
            else deaths++;
            if (species.tree() && kind==1) trees++;
            last=species.id()+" "+(kind==0?"всход":kind==1?"рост":"гибель")+" @ "+pos.toShortString();
        }
    }

    static void start(MinecraftServer server) {
        Path dir=server.getWorldPath(LevelResource.ROOT);
        settings=dir.resolve("terravita-test.properties");
        csv=dir.resolve("terravita-changes.csv");
        speed=1; hud=true; elapsed=turn=0; cursor=particles=0;
        shownDay=shownSpeed=0;
        shownLock=false;
        SeasonClock.reset(); ForestStats.reset();
        seen.clear(); conf.clear(); observers.clear(); writeFailed=false;
        all.newPlants=all.stages=all.deaths=all.trees=0; all.last="—";
        if (!TerraVita.active || !Files.isRegularFile(settings)) return;
        try (Reader in=Files.newBufferedReader(settings)) {
            conf.load(in);
            String value=conf.getProperty("speed","1").trim();
            int n=value.equalsIgnoreCase("max")?MAX:Integer.parseInt(value);
            if (n<1 || n>MAX) throw new IllegalArgumentException("speed must be 1..256 or max");
            hud=Boolean.parseBoolean(conf.getProperty("hud","true").trim());
            speed=n;
            LogUtils.getLogger().info("[TerraVita] Test mode speed={} hud={}",speed,hud);
        } catch (IOException | IllegalArgumentException ex) {
            LogUtils.getLogger().warn("[TerraVita] Invalid test profile, using normal speed",ex);
        }
    }

    static boolean configure(int multiplier,boolean show) {
        if (multiplier<1 || multiplier>MAX || settings==null) return false;
        Properties result=new Properties();
        result.putAll(conf);
        result.setProperty("speed",multiplier==MAX?"max":Integer.toString(multiplier));
        result.setProperty("hud",Boolean.toString(show));
        try {
            Path temp=Files.createTempFile(settings.getParent(),"terravita-speed-",".tmp");
            try (Writer out=Files.newBufferedWriter(temp)) { result.store(out,"TerraVita world test"); }
            Files.move(temp,settings,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            LogUtils.getLogger().warn("[TerraVita] Cannot save speed",ex);
            return false;
        }
        if (speed!=multiplier) { seen.clear(); TerraVita.discovery.clear(); }
        shownDay=0;
        conf.clear(); conf.putAll(result);
        speed=multiplier; hud=show;
        return true;
    }

    static void forget(long key) { seen.remove(key); }
    static void resetSchedule() { seen.clear(); }
    static void begin(ServerLevel l) {
        if (speed==1) return;
        elapsed+=speed;
        turn++; particles=0;
    }

    // Backdate ecological timestamps by the extra ticks only. This avoids a
    // discontinuity after a reload, a change of speed or a border crossing.
    static void advance(Patch p,long dt) {
        if (dt<=0 || p.protectedArea) return;
        if (p.nextWild>0) p.nextWild-=dt;
        p.nextPass-=dt;
        p.plants.replaceAll((pos,t)->t.species().available()?t.shift(dt):t);
        p.seeds.replaceAll((pos,s)->!s.species().available()?s:new Patch.Seeds(s.species(),s.origin(),s.born(),s.count(),
                s.next()-dt,s.ashore(),s.accelerated()+dt));
        p.soil.replaceAll((pos,s)->new Patch.Cell(s.moisture(),s.nutrients(),s.humus(),s.tick()-dt));
        Habitat h=p.habitat;
        h.sites.replaceAll((pos,s)->new Habitat.Site(s.waterTable(),s.ph(),s.progress(),s.time()-dt,s.disturbance()));
        for (var v:h.health.values()) {
            v.last-=dt;
            if (v.fire>0) v.fire=Math.max(1,v.fire-dt);
            if (v.pollinated>0) v.pollinated=Math.max(0,v.pollinated-dt);
            if (v.grazed>0) v.grazed=Math.max(0,v.grazed-dt);
        }
        h.wood.replaceAll((pos,w)->new Habitat.Litter(w.last()-dt,w.rot(),w.fungus(),w.stump()));
        h.mulch.replaceAll((pos,m)->new Habitat.Mulch(m.last()-dt,m.mass(),m.rot(),m.visible(),m.natural()));
        h.hives.replaceAll((pos,c)->c.shift(dt));
        h.sediment.replaceAll((pos,s)->new Habitat.Load(s.material(),s.next()-dt,s.distance()));
        h.nextBank=Math.max(0,h.nextBank-dt);
        h.nextFire-=dt; h.nextRot-=dt; h.nextHive-=dt;
    }

    static boolean prepare(long key,LevelChunk chunk,Patch p,long now) {
        if (speed==1) return true;
        Long last=seen.put(key,now);
        if (last!=null && last==now) return false;
        // No catch-up bursts after unloading or stepping out of simulation distance.
        long dt=Math.min(3000L,Math.clamp(last==null?1L:now-last,1,80)*(speed-1));
        if (p!=null && p.simulated()) {
            advance(p,dt);
            chunk.setUnsaved(true);
        }
        TerraVita.discovery.computeIfPresent(key,(k,next)->next-dt);
        return true;
    }

    static void nearby(ServerLevel l,long now,long start) {
        if (speed==1 || l.players().isEmpty()) return;
        int players=l.players().size();
        for (int i=0;i<20 && System.nanoTime()-start<6_000_000L;i++) {
            int n=Math.floorMod(cursor++,49*players);
            ChunkPos center=l.players().get(n%players).chunkPosition();
            int k=n/players;
            long key=ChunkPos.asLong(center.x+k%7-3,center.z+k/7-3);
            TerraVita.visit(l,key,now);
        }
    }

    static void change(ServerLevel l,BlockPos root,int kind,Species species) {
        all.add(root,kind,species);
        if (speed==1) return;
        boolean visible=false;
        for (ServerPlayer player:l.players()) if (player.distanceToSqr(root.getX()+.5,root.getY(),root.getZ()+.5)<48*48) {
            observers.computeIfAbsent(player.getUUID(),key->new Counts()).add(root,kind,species);
            visible=true;
        }
        if (hud && visible && particles<4) {
            particles++;
            l.sendParticles(kind==2?ParticleTypes.SMOKE:kind==1?ParticleTypes.END_ROD:ParticleTypes.HAPPY_VILLAGER,
                    root.getX()+.5,root.getY()+1.25,root.getZ()+.5,4,.25,.25,.25,.01);
        }
    }

    static String summary() {
        return String.format(Locale.ROOT,"×%d HUD=%s  +%.2f сут.  всходы %d  рост %d (деревья %d)  гибель %d  %s",
                speed,hud,elapsed/24000.,all.newPlants,all.stages,all.trees,all.deaths,all.last);
    }
    static void showDate(ServerLevel l) {
        if (speed==1 || !hud || l.players().isEmpty()) return;
        var reading=SeasonClock.read(l);
        boolean locked=SeasonClock.locked() || TerraVita.paused;
        if (shownDay==reading.day() && shownSpeed==speed && shownLock==locked && l.getGameTime()%20!=0) return;
        shownDay=reading.day();
        shownSpeed=speed;
        shownLock=locked;
        String label=(locked?"§7⏸ ":"§f")+reading.date();
        for (ServerPlayer player:l.players()) {
            var c=observers.computeIfAbsent(player.getUUID(),k->new Counts());
            player.displayClientMessage(Component.literal(String.format(Locale.ROOT,
                    "§6×%d  %s  §a+%d §b↑%d §c−%d  §748 м",speed,label,
                    c.newPlants,c.stages,c.deaths)),true);
        }
    }
    static void report(ServerLevel l,long now) {
        if (speed==1) return;
        showDate(l);
        if (turn%100!=0 || writeFailed) return;
        String label=SEASONS[Waters.season(l).ordinal()];
        try {
            boolean header=!Files.exists(csv) || Files.size(csv)==0;
            String row=String.format(Locale.ROOT,"%d,%d,%.3f,%s,%d,%d,%d,%d,%d,%d,%d,%d,%d%n",
                    now,speed,elapsed/24000.,label,all.newPlants,all.stages,all.trees,all.deaths,
                    Dispersal.released,Dispersal.germinated,Riverbed.eroded,Riverbed.transported,Riverbed.deposited);
            String titles="game_tick,speed,session_days,season,new_plants,growth_steps,tree_segments,losses,seeds,germinated,eroded,transported,deposited\n";
            Files.writeString(csv,(header?titles:"")+row,StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            var forest=csv.resolveSibling("terravita-forest.csv");
            Files.writeString(forest,ForestStats.csv(l,!Files.exists(forest) || Files.size(forest)==0),
                    StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            var reading=SeasonClock.read(l);
            if (reading.external()) {
                var snow=csv.resolveSibling("terravita-season.csv");
                String head="game_tick,speed,subseason,cycle_tick,year_ticks,day,locked,raining,samples,snow,thaw,frozen,opened\n";
                Files.writeString(snow,(!Files.exists(snow) || Files.size(snow)==0?head:"")+
                        String.format(Locale.ROOT,"%d,%d,%s,%d,%d,%d,%s,%s,%d,%d,%d,%d,%d%n",
                                now,speed,reading.sub(),reading.ticks(),reading.period(),reading.day(),
                                SeasonClock.locked(),l.isRaining(),SeasonalSnow.samples,SeasonalSnow.placed,
                                SeasonalSnow.thawed,SeasonalSnow.frozen,SeasonalSnow.opened),
                        StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            }
            var bees=csv.resolveSibling("terravita-bees.csv");
            for (var player:l.players()) Files.writeString(bees,BeePopulation.csv(l,player.blockPosition(),
                    !Files.exists(bees) || Files.size(bees)==0),StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            if (turn<=300 || turn%1200==0) {
                for (var player:l.players()) LogUtils.getLogger().info("[TerraVita] {} {}",
                        SeasonClock.read(l).description(),ForestStats.summary(l,player.blockPosition()));
                LogUtils.getLogger().info("[TerraVita] {}",summary());
                for (var player:l.players()) LogUtils.getLogger().info("[TerraVita] {}",BeePopulation.summary(l,player.blockPosition()));
            }
        } catch (IOException error) {
            writeFailed=true;
            LogUtils.getLogger().warn("[TerraVita] Cannot append test measurements",error);
        }
    }
}
