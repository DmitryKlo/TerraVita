package dev.terravita;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.commands.Commands;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Test JAR only. Nine independent, open-air colonies in an empty test world.
 * No refills, artificial worker births or protection from vanilla bee AI. */
@EventBusSubscriber(modid="terravita")
public final class ApiaryCheck {
    static final String[] names={"bare","two","four","six","eight","twelve","twenty","springSummer","pulse"};
    static final int[] feeds={0,2,4,6,8,12,20,12,16};
    static final int[] current=new int[9];
    static final Path OUT=Path.of("apiary.csv");
    static long start=-1;
    static boolean normal;

    static BlockPos home(int i) { return new BlockPos((i%3-1)*68,0,(i/3-1)*68); }
    static void feed(ServerLevel l,int i,int n) {
        if (current[i]==n) return;
        for (int k=0;k<feeds[i];k++) {
            BlockPos at=home(i).offset(k%5-2,0,k/5+2);
            BiomeCheck.set(l,at.below(),k<n?Blocks.GRASS_BLOCK:Blocks.BEDROCK);
            BiomeCheck.set(l,at,k<n?Blocks.DANDELION:Blocks.AIR);
        }
        current[i]=n;
    }

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("apiaryinit").requires(s->s.hasPermission(4)).executes(c->{
            ServerLevel l=c.getSource().getLevel();
            if (Files.exists(OUT) || !l.players().isEmpty()) return 0;
            Arrays.fill(current,-1);
            for (int i=0;i<9;i++) if (!Waters.margin(l,home(i),17)) {
                c.getSource().sendFailure(Component.literal("APIARY_WAIT "+i)); return 0;
            }
            for (int i=0;i<9;i++) {
                var q=home(i);
                BiomeCheck.set(l,q.below(),Blocks.BEDROCK);
                feed(l,i,feeds[i]);
                Check.check(Wildlife.nest(l,q,Direction.NORTH,i==0?null:q.offset(-2,0,2),q,List.of()),"fixture "+i);
            }
            try {
                Files.writeString(OUT,"tick,season,phase,day,rain,site,blooms,out,in,stores,nest\n",StandardOpenOption.CREATE_NEW);
            } catch (IOException e) { throw new UncheckedIOException(e); }
            normal=Files.isRegularFile(Path.of("normal.time"));
            TestMode.configure(normal?1:256,false);
            start=l.getGameTime();
            TerraVita.paused=false;
            c.getSource().sendSuccess(()->Component.literal("APIARY_START"),false);
            return 1;
        }));
    }

    @SubscribeEvent
    static void record(ServerTickEvent.Post e) {
        if (start<0) return;
        ServerLevel l=e.getServer().overworld();
        long ticks=l.getGameTime()-start;
        if (normal) {
            // At x1 the weather and bee AI share a clock. Rain one full day out of twelve.
            if (ticks%288000==120000) l.setWeatherParameters(0,24000,true,false);
            if (ticks%288000==144000) l.setWeatherParameters(30000,0,false,false);
            if (ticks%1200!=0) return;
        } else {
            if (ticks>=9000 && ticks%9000==0) l.setWeatherParameters(0,2400,true,false);
            if (ticks>=9000 && ticks%9000==2250) l.setWeatherParameters(30000,0,false,false);
            if (ticks%25!=0) return;
        }
        var r=SeasonClock.read(l);
        feed(l,7,r.season()==Waters.Season.SPRING || r.season()==Waters.Season.SUMMER?12:0);
        feed(l,8,r.season()==Waters.Season.SPRING?8:r.season()==Waters.Season.SUMMER?16:4);
        if (normal?ticks%12000!=0:ticks%125!=0 && ticks!=25) return;
        StringBuilder rows=new StringBuilder();
        for (int i=0;i<9;i++) {
            var at=home(i);
            var h=Habitat.read(l,at);
            var c=h==null?null:h.hives.get(at);
            int flying=BeePopulation.flying(l,at).size();
            int in=l.getBlockEntity(at) instanceof BeehiveBlockEntity hive?hive.getOccupantCount():0;
            rows.append(String.format(Locale.ROOT,"%d,%s,%d,%b,%b,%s,%d,%d,%d,%.4f,%d%n",
                    ticks,r.season(),r.ticks(),l.isDay(),l.isRaining(),names[i],Wildlife.blossom(l,at).size(),
                    flying,in,c==null?0:c.stores(),c==null?0:1));
        }
        try { Files.writeString(OUT,rows,StandardOpenOption.APPEND); }
        catch (IOException ioe) { throw new UncheckedIOException(ioe); }
        if (ticks>=(normal?2304000:36000)) {
            start=-1;
            System.out.println("APIARY_DONE");
            TerraVita.paused=true;
        }
    }
}
