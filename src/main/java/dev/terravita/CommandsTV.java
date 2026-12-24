package dev.terravita;

import com.mojang.brigadier.arguments.*;
import dev.terravita.api.*;
import java.util.*;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import static net.minecraft.commands.Commands.*;

final class CommandsTV {
    static com.mojang.brigadier.Command<CommandSourceStack> inWorld(
            com.mojang.brigadier.Command<CommandSourceStack> command) {
        return context->{
            if (!EcosystemBridge.ready(context.getSource().getLevel()))
                throw new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(
                        Component.literal("TerraVita requires the active Overworld")).create();
            return command.run(context);
        };
    }

    static void register(RegisterCommandsEvent event) {
        // Minecraft parses datapack functions before there is a level. Compiled
        // commands can later run in any dimension, so check the real source too.
        var root=literal("terravita").requires(s->s.getLevel()==null ||
                TerraVita.active && s.getLevel().dimension()==net.minecraft.world.level.Level.OVERWORLD);
        DataCommands.add(root);
        root.then(literal("speed").requires(s->s.hasPermission(2))
                .executes(inWorld(c->reply(c.getSource(),TestMode.summary())))
                .then(literal("max").executes(inWorld(c->speed(c.getSource(),TestMode.MAX,true))))
                .then(literal("normal").executes(inWorld(c->speed(c.getSource(),1,TestMode.hud))))
                .then(argument("multiplier",IntegerArgumentType.integer(1,TestMode.MAX)).executes(inWorld(c->
                        speed(c.getSource(),IntegerArgumentType.getInteger(c,"multiplier"),TestMode.hud)))));
        root.then(literal("monitor").requires(s->s.hasPermission(2))
                .then(argument("value",BoolArgumentType.bool()).executes(inWorld(c->
                        speed(c.getSource(),TestMode.speed,BoolArgumentType.getBool(c,"value"))))));
        root.then(literal("bees").executes(inWorld(c->reply(c.getSource(),BeePopulation.summary(
                c.getSource().getLevel(),BlockPos.containing(c.getSource().getPosition()))))));
        root.then(literal("forest").executes(inWorld(c->reply(c.getSource(),ForestStats.summary(
                c.getSource().getLevel(),BlockPos.containing(c.getSource().getPosition()))))));
        root.then(literal("season").executes(inWorld(c->{
            var date=SeasonClock.read(c.getSource().getLevel());
            return reply(c.getSource(),date.description()+" · ×"+TestMode.speed+
                    (SeasonClock.locked()?" · календарь остановлен":"")+
                    (date.external() && TestMode.speed>1?" · снег +"+SeasonalSnow.placed+" −"+SeasonalSnow.thawed+
                            " · лёд +"+SeasonalSnow.frozen+" −"+SeasonalSnow.opened:""));
        })));
        root.then(literal("soil").executes(inWorld(c->{
            var src=c.getSource();
            return reply(src,describe(src.getLevel(),BlockPos.containing(src.getPosition()).below(),false));
        })));
        root.then(literal("inspect").requires(s->s.hasPermission(2))
                .then(argument("pos",BlockPosArgument.blockPos()).executes(inWorld(c->reply(c.getSource(),
                        describe(c.getSource().getLevel(),BlockPosArgument.getLoadedBlockPos(c,"pos"),true))))));
        root.then(literal("species").executes(inWorld(c->reply(c.getSource(),
                Species.all().stream().filter(Species::plantable).map(Species::id).toList().toString()))));
        root.then(literal("trace").requires(s->s.hasPermission(2))
                .then(argument("origin",BlockPosArgument.blockPos()).executes(inWorld(c->{
                    var src=c.getSource();
                    BlockPos origin=BlockPosArgument.getBlockPos(c,"origin");
                    int afloat=0, land=0, lots=0;
                    StringBuilder detail=new StringBuilder();
                    for (long key:TerraVita.loaded) {
                        Patch p=Patch.existing(src.getLevel().getChunkSource().getChunkNow((int)key,(int)(key>>32)));
                        if (p==null) continue;
                        for (var e:p.seeds.entrySet()) {
                            var lot=e.getValue();
                            if (lot.origin()!=origin.asLong()) continue;
                            if (lot.ashore()) land+=lot.count();
                            else afloat+=lot.count();
                            if (++lots<=12) detail.append("\n").append(lot.species().id()).append(" ×")
                                    .append(lot.count()).append(" @ ").append(e.getKey().toShortString())
                                    .append(" t=").append(lot.born()).append(lot.ashore()?" берег":" вода");
                        }
                    }
                    return reply(src,"Загружено партий "+lots+", на воде "+afloat+", на берегу "+land+detail
                            +SeedJournal.of(src.getLevel()).describe(src.getLevel(),origin));
                }))));
        root.then(literal("status").requires(s->s.hasPermission(2)).executes(inWorld(c->{
            long[] times=Arrays.copyOf(TerraVita.costs,Math.min(TerraVita.ticks,TerraVita.costs.length));
            Arrays.sort(times);
            return reply(c.getSource(),"chunks="+TerraVita.loaded.size()+" peak="+TerraVita.maxQueue+
                    " visits="+TerraVita.inspected+" flowSamples="+Waters.samples+
                    " speed="+TestMode.speed+" beesOnly="+TerraVita.beesOnly+" blocked="+Ecology.blocked+" eroded="+Riverbed.eroded+
                    " transported="+Riverbed.transported+" deposited="+Riverbed.deposited+" paused="+TerraVita.paused+" claimsLock="+TerraVita.unverifiedClaims+
                    " season="+Waters.season(c.getSource().getLevel())+
                    " released="+Dispersal.released+" steps="+Dispersal.moved+" settled="+Dispersal.settled+
                    " sprouted="+Dispersal.germinated+" lost="+Dispersal.lost+
                    (times.length==0?"":" tick_us p50="+times[times.length/2]/1000+" p95="+times[times.length*95/100]/1000));
        })));
        root.then(literal("pause").requires(s->s.hasPermission(2))
                .then(argument("value",BoolArgumentType.bool()).executes(inWorld(c->{
                    TerraVita.paused=BoolArgumentType.getBool(c,"value");
                    TestMode.resetSchedule();
                    return reply(c.getSource(),"paused="+TerraVita.paused);
                }))));
        root.then(literal("protect").requires(s->s.hasPermission(2))
                .then(argument("pos",BlockPosArgument.blockPos()).then(argument("value",BoolArgumentType.bool()).executes(inWorld(c->{
                    LevelChunk chunk=Patch.loaded(c.getSource().getLevel(),BlockPosArgument.getLoadedBlockPos(c,"pos"));
                    if (chunk==null) return 0;
                    Patch.edit(chunk).protectedArea=BoolArgumentType.getBool(c,"value");
                    WinterCover.load(chunk);
                    return reply(c.getSource(),chunk.getPos()+" protected="+chunk.getData(Patch.TYPE).protectedArea);
                })))));
        root.then(RuleCommands.build());
        // Resolve the registry at execution time. Commands are built before the
        // server starts and a datapack can add or retire species on /reload.
        root.then(literal("adopt").requires(s->s.hasPermission(2))
                .then(argument("root",BlockPosArgument.blockPos()).executes(inWorld(c->{
                    var at=BlockPosArgument.getLoadedBlockPos(c,"root");
                    boolean result=EcosystemBridge.adoptTree(c.getSource().getLevel(),at);
                    reply(c.getSource(),"adopt "+at.toShortString()+" "+result);
                    return result?1:0;
                }))));
        for (String op:List.of("plant","release","checkplant")) {
            root.then(literal(op).requires(s->s.hasPermission(2))
                    .then(argument("species",net.minecraft.commands.arguments.ResourceLocationArgument.id())
                    .suggests((c,b)->SharedSuggestionProvider.suggest(Species.all().stream()
                            .filter(Species::plantable).map(Species::id),b))
                    .then(argument("pos",BlockPosArgument.blockPos()).executes(inWorld(c->{
                        var id=net.minecraft.commands.arguments.ResourceLocationArgument.getId(c,"species");
                        if (id.getNamespace().equals("minecraft"))
                            id=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("terravita",id.getPath());
                        var s=Rules.current().byId().get(id);
                        if (s==null || !s.plantable()) {
                            c.getSource().sendFailure(Component.literal("Unknown or disabled species "+id));
                            return 0;
                        }
                        ServerLevel level=c.getSource().getLevel();
                        BlockPos pos=BlockPosArgument.getLoadedBlockPos(c,"pos");
                        if (op.equals("checkplant")) {
                            var result=EcosystemBridge.checkPlanting(level,pos,id);
                            reply(c.getSource(),s.id()+" "+pos.toShortString()+" "+result);
                            return result==dev.terravita.api.TerraVitaApi.PlantingResult.READY?1:0;
                        }
                        boolean result=op.equals("plant") ? EcosystemBridge.plant(level,pos,id) :
                                EcosystemBridge.release(level,pos,id,16);
                        reply(c.getSource(),op+" "+s.id()+" "+pos.toShortString()+" "+result);
                        return result ? 1 : 0;
                    })))));
        }
        event.getDispatcher().register(root);
    }

    private static int speed(CommandSourceStack src,int multiplier,boolean hud) {
        if (!TestMode.configure(multiplier,hud)) {
            src.sendFailure(Component.literal("Не удалось записать terravita-test.properties"));
            return 0;
        }
        return reply(src,TestMode.summary());
    }

    private static int reply(CommandSourceStack src,String msg) {
        src.sendSuccess(()->Component.literal(msg),false);
        return 1;
    }

    static String describe(ServerLevel level,BlockPos pos,boolean detail) {
        LevelChunk chunk=Patch.loaded(level,pos);
        if (chunk==null || level.dimension()!=net.minecraft.world.level.Level.OVERWORLD) return "Нет данных";
        Patch patch=Patch.existing(chunk);
        SoilSample s=SoilApi.sample(level,pos).orElse(null);
        StringBuilder out=new StringBuilder(pos.toShortString()+"  ");
        if (s!=null) {
            out.append(String.format(Locale.ROOT,"качество %.0f%%  влага %.0f%%  питание %.0f%%  органика %.0f%%  pH %.1f  дренаж %.0f%%",
                    s.quality()*100,s.moisture()*100,s.nutrients()*100,s.organicMatter()*100,s.pH(),s.drainage()*100));
            var habitat=SoilApi.habitat(level,pos).orElseThrow();
            out.append(String.format(Locale.ROOT,"  t=%.1f °C  свет %d  грунтовые воды %.1f м  плотность %.0f%%  кроны %.0f%%  %s %.0f%%",
                    habitat.temperature(),habitat.light(),habitat.groundwaterDepth(),habitat.density()*100,habitat.canopy()*100,
                    habitat.community(),habitat.succession()*100));
            if (s.flooded()) out.append("  затоплено");
            if (detail) for (Species species:Species.all()) if (species.available()) {
                String reason=!species.plantable()?"отключено":!species.accepts(level,pos)?"ограничение места":
                        switch (species.site(level,pos,s)) {
                            case READY -> "подходит";
                            case ACIDITY -> "кислотность";
                            case FLOODED -> "под водой";
                            case DRY -> "сухо";
                            case NUTRIENTS -> "мало питания";
                            case LIGHT -> "мало света";
                            case DRAINAGE -> "рыхлый песок или гравий";
                            case TOO_WARM -> "слишком тепло";
                            case TOO_WET -> "слишком сыро";
                            case NEEDS_SAND -> "нужен песок";
                            default -> "неподходящий грунт";
                        };
                out.append("\n").append(species.id()).append(" · ").append(reason);
            }
        } else out.append(level.getBlockState(pos).getBlock());
        if (patch!=null) {
            BlockPos root=patch.owners.containsKey(pos)?BlockPos.of(patch.owners.get(pos)):
                    patch.plants.containsKey(pos)?pos:pos.above();
            var owner=Patch.existing(Patch.loaded(level,root));
            var plant=owner==null?null:owner.plants.get(root);
            if (plant!=null) {
                out.append("  ").append(plant.species().id()).append(String.format(Locale.ROOT," возраст %.2f сут.",
                        (level.getGameTime()-plant.born())/24000.));
                if (plant.tree()!=null) {
                    var t=plant.tree();
                    out.append(t.natural?"  природное":"  посажено").append("  древесина ").append(t.seedling?0:plant.blocks().size())
                            .append("  листва ").append(t.liveLeaves()).append("  побеги ").append(t.tips.size())
                            .append("  блоки ").append(t.used(plant.blocks().size())).append('/').append(t.blockLimit)
                            .append("  зимний резерв ").append(t.dormant.size())
                            .append("  цель кроны ").append(t.crownWidth).append(" бл.")
                            .append("  основание до ").append(t.trunkWidth).append('×').append(t.trunkWidth)
                            .append(t.giant?"  исполин":"")
                            .append("  корень ").append(root.toShortString());
                } else if (!plant.species().tree()) out.append("  стадия ").append(plant.herbStage());
            }
            var h=patch.habitat;
            var mulch=h.mulch.get(pos);
            if (mulch!=null) out.append(String.format(Locale.ROOT,"  опад %.0f  разложение %.0f%%",mulch.mass(),100*mulch.rot()));
            var v=owner==null?null:owner.habitat.health.get(root);
            if (v!=null) out.append(String.format(Locale.ROOT,"  короед %.0f%% болезнь %.0f%% пожар %b опыление %b",
                    v.beetles*100,v.disease*100,v.fire!=0,v.pollinated>level.getGameTime()));
            var colony=h.hives.get(pos);
            if (colony!=null) out.append(String.format(Locale.ROOT,"  пчёл %d  запас %.1f/%.1f  медоносов %d",
                    colony.strength(),Math.max(0,colony.stores()),Rule.STORAGE.f(),Wildlife.blossom(level,pos).size()));
            if (h.wood.containsKey(pos)) out.append(" ").append(h.wood.get(pos));
            if (detail) out.append(" валежник=").append(h.wood.size()).append(" семьи=").append(h.hives.size())
                    .append(" наносы=").append(h.sediment.size());
            if (detail) out.append("\nplants=").append(patch.plants.size()).append(" seeds=")
                    .append(patch.seeds.values().stream().mapToInt(Patch.Seeds::count).sum())
                    .append(" protected=").append(patch.protectedArea);
        }
        if (detail) {
            BlockPos water=Waters.open(level,pos)?pos:Soils.shore(level,pos).water();
            if (water!=null) {
                int depth=1;
                while (depth<32 && Waters.water(level.getBlockState(water.below(depth)))) depth++;
                Waters.Flow f=Waters.flow(level,water,true);
                out.append("\nwater=").append(water.toShortString()).append(" depth=").append(depth)
                        .append(" bankY=").append(pos.getY()-water.getY()).append(" flow=").append(f==null?"pending":f);
            }
            out.append(" season=").append(Waters.season(level));
        }
        return out.toString();
    }
}
