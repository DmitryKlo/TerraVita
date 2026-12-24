package example.farm;

import dev.terravita.api.*;
import dev.terravita.api.TerraVitaApi.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Runs in a separate mod compiled only against the API artifact. Use a disposable world. */
final class ExtensionProbe {
    private static final BlockPos SOIL=new BlockPos(4,245,4),ROOT=SOIL.above();
    private static final BlockPos WATER=new BlockPos(-2,245,0),HERB=SOIL.east(9);
    private static final ResourceLocation BIRCH=ResourceLocation.parse("grove:pink_birch");
    private static final ResourceLocation DAISY=ResourceLocation.parse("grove:meadow_daisy");
    private static int passed,soilEvents,plantEvents,releaseEvents,growthAttempts,growthSteps;
    private static boolean veto,blockGrowth,vetoSpecies;
    private static int attempts,adoptions;
    private static long revision;
    private static boolean overrideClimate,denySoil,brokenProtection;
    private static int dates;

    static void register() {
        var bus=NeoForge.EVENT_BUS;
        bus.addListener(ExtensionProbe::registerCommands);
        bus.addListener(ExtensionProbe::protection);
        bus.addListener(ExtensionProbe::planting);
        bus.addListener(ExtensionProbe::changed);
        bus.addListener(ExtensionProbe::observe);
        bus.addListener(ExtensionProbe::growth);
        bus.addListener(ExtensionProbe::reload);
        bus.addListener(ExtensionProbe::integrations);
        bus.addListener(ExtensionProbe::calendar);
    }
    private static void integrations(RegisterIntegrationsEvent event) {
        event.microclimate(ResourceLocation.parse("soilconsumer:greenhouse"),(l,soil,previous)->{
            if (!overrideClimate || !SOIL.equals(soil)) return previous;
            check(SoilApi.amend(l,soil,0,.1f,0).isEmpty(),"no writes from climate provider");
            var raw=SoilApi.habitat(l,soil).orElseThrow();
            check(raw.temperature()==previous.temperature(),"reentrant reads use baseline");
            check(previous.moistureOffset()==.03f,"biome climate precedes provider");
            return new RegisterIntegrationsEvent.Conditions(22,false,.25f);
        });
        var probe=ResourceLocation.parse("soilconsumer:recursive");
        event.meter(probe,new Metric(1,"check"),(level,pos)->{
            check(TerraVitaApi.measure(level,pos,probe).isEmpty(),"recursive meter");
            check(SoilApi.amend(level,pos,0,.04f,0).isEmpty(),"meter cannot write");
            return OptionalInt.of(42);
        });
        event.protection("soilconsumer",(l,pos,operation)->{
            if (brokenProtection && pos.equals(SOIL)) throw new IllegalStateException("intentional adapter failure");
            return !denySoil || !pos.equals(SOIL);
        });
    }
    private static void calendar(CalendarEvent e) { dates++; }
    private static void check(boolean success,String name) {
        if (!success) throw new AssertionError(name);
        passed++;
    }
    private static void invalid(Runnable action) {
        try { action.run(); throw new AssertionError("Invalid input accepted"); }
        catch (IllegalArgumentException expected) { passed++; }
    }
    private static void immutable(Runnable action) {
        try { action.run(); throw new AssertionError("Mutable snapshot"); }
        catch (UnsupportedOperationException expected) { passed++; }
    }
    private static void reload(RulesChangedEvent e) { revision=e.revision; }
    private static void protection(HabitatEditEvent e) {
        if (veto && (e.kind==HabitatEditEvent.Kind.SOIL && e.pos.equals(SOIL.offset(3,0,3)) ||
                e.kind==HabitatEditEvent.Kind.GROW && (e.pos.equals(ROOT) || e.pos.equals(WATER))))
            e.setCanceled(true);
    }
    private static void planting(PlantingEvent e) {
        if (!e.species.equals(BIRCH)) return;
        if (e.cause==PlantingEvent.Cause.PLANTING && e.root.equals(ROOT)) {
            attempts++;
            check(e.soil.equals(SOIL) && e.level.getBlockState(ROOT).isAir(),"before seedling");
            check(!TerraVitaApi.plant(e.level,e.soil,e.species),"no recursive planting");
        }
        if (e.cause==PlantingEvent.Cause.NATURAL) adoptions++;
        if (vetoSpecies) e.setCanceled(true);
    }
    private static void changed(SoilChangedEvent e) {
        if (!e.pos.equals(SOIL)) return;
        soilEvents++;
        check(SoilApi.habitat(e.level,e.pos).orElseThrow().equals(e.after),"committed soil snapshot");
        check(SoilApi.amend(e.level,e.pos,0,.05f,0).isEmpty(),"recursive edit blocked");
    }
    private static void observe(EcologyEvent e) {
        if (e.kind==EcologyEvent.Kind.PLANTED && e.pos.equals(ROOT)) plantEvents++;
        if (e.kind==EcologyEvent.Kind.GREW && e.pos.equals(ROOT)) growthSteps++;
        if (e.kind==EcologyEvent.Kind.SEEDS_RELEASED && e.pos.equals(WATER) && e.species.filter(BIRCH::equals).isPresent())
            releaseEvents++;
    }
    private static void growth(GrowthEvent e) {
        if (!ROOT.equals(e.root) || !e.species.equals(BIRCH)) return;
        growthAttempts++;
        if (blockGrowth) e.setCanceled(true);
        else e.setMultiplier(Math.min(16,2*e.multiplier()));
    }

    private static void tags(ServerLevel l) {
        BlockPos bush=ROOT.west(4),rose=ROOT.west(6);
        l.setBlock(bush.below(),Blocks.GRASS_BLOCK.defaultBlockState(),2);
        l.setBlock(rose.below(),Blocks.GRASS_BLOCK.defaultBlockState(),2);
        l.setBlock(bush,Blocks.FLOWERING_AZALEA.defaultBlockState(),2);
        l.setBlock(rose,Blocks.WITHER_ROSE.defaultBlockState(),2);
        check(net.minecraft.world.entity.EntityType.PANDA.is(EcosystemTags.FRUIT_EATERS),"entity type tag");
        var food=TerraVitaApi.forage(l,ROOT);
        check(food.contains(bush) && !food.contains(rose),"nectar tag and exclusion");
        immutable(food::clear);
    }
    private static void adopt(ServerLevel l) {
        var tree=ROOT.north(11).east(18);
        l.setBlock(tree.below(),Blocks.CALCITE.defaultBlockState(),2);
        for (int y=0;y<4;y++) l.setBlock(tree.above(y),Blocks.BIRCH_LOG.defaultBlockState(),2);
        var top=tree.above(4);
        for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++)
            l.setBlock(top.offset(x,0,z),Blocks.CHERRY_LEAVES.defaultBlockState(),2);
        vetoSpecies=true;
        try {
            check(!TerraVitaApi.adoptTree(l,tree) && adoptions==1 && TerraVitaApi.plantAt(l,tree).isEmpty(),
                    "cancelled natural adoption");
        } finally { vetoSpecies=false; }
        check(TerraVitaApi.adoptTree(l,tree) && adoptions==2,"survey an existing tree");
        var plant=TerraVitaApi.plantAt(l,top).orElseThrow();
        check(plant.species().equals(BIRCH) && plant.tree().orElseThrow().natural(),"identify stem plus foliage");
        check(!TerraVitaApi.adoptTree(l,tree),"no double registration");
    }
    private static void setup(ServerLevel l) {
        check(TerraVitaApi.VERSION==1 && SoilApi.VERSION==1,"API versions");
        var cfg=TerraVitaApi.configuration(l).orElseThrow();
        check(revision>0 && revision==cfg.revision(),"committed revision");
        check(cfg.settings().get("bees.flowersPerBee").value()==9,"world override after pack");
        check(cfg.settings().get("litter.nutrients").value()==.006,"pack after common config");
        check(cfg.settings().get("plants.pioneers").value()==0,"common config");
        check(cfg.soilOverrides().get(ResourceLocation.parse("minecraft:calcite")).pH()==6.8f,"custom soil");
        check(cfg.biomeOverrides().get(ResourceLocation.parse("minecraft:forest")).temperatureOffset()==1.5f,
                "custom biome");
        check(SoilApi.cell(new BlockPos(-1,25,-5)).equals(new BlockPos(-4,25,-8)),"negative cells");
        immutable(cfg.settings()::clear);
        var registry=TerraVitaApi.species(l);
        check(registry.get(BIRCH).dispersal()==Dispersal.STREAM && registry.get(BIRCH).growthRate()==1.2,
                "custom tree traits");
        check(registry.get(DAISY).stem().isEmpty(),"custom herb");
        var shape=registry.get(BIRCH).architecture().orElseThrow();
        check(shape.height()==1.1 && shape.branching()==1.2 && shape.minCrown()==6,"custom geometry");
        check(registry.get(BIRCH).sites().substrates().contains("#minecraft:dirt"),"block tag selector");
        check(registry.get(ResourceLocation.parse("terravita:cherry")).flowering().contains(Season.SUMMER),
                "mod profile applied");
        immutable(registry::clear);
        immutable(registry.get(BIRCH).flowering()::clear);
        check(TerraVitaApi.speciesFor(l,new ItemStack(Items.PINK_PETALS)).orElseThrow().equals(BIRCH),"custom item");
        check(TerraVitaApi.speciesFor(l,new ItemStack(Items.OAK_SAPLING)).orElseThrow().getPath().equals("oak"),
                "native sapling priority");
        check(TerraVitaApi.calendar(l).orElseThrow().day()>=1 && dates>0,"season query and event");
        check(TerraVitaApi.status(l).orElseThrow().revision()==revision,"status query");
        check(TerraVitaApi.bees(l,ROOT).orElseThrow().total()>=0,"census");
        check(!TerraVitaApi.feedColony(l,ROOT,1) && TerraVitaApi.colonyAt(l,ROOT).isEmpty(),"missing colony");
        check(TerraVitaApi.species(l.getServer().getLevel(ServerLevel.NETHER)).isEmpty(),"other dimension");
        check(CompletableFuture.supplyAsync(()->TerraVitaApi.chunk(l,ROOT).isEmpty() &&
                !TerraVitaApi.plant(l,SOIL,BIRCH) && SoilApi.sample(l,SOIL).isEmpty()).orTimeout(3,TimeUnit.SECONDS).join(),
                "worker thread");
        var far=ROOT.east(400000);
        int loaded=l.getChunkSource().getLoadedChunksCount();
        check(TerraVitaApi.chunk(l,far).isEmpty() && TerraVitaApi.nearby(l,far,32).isEmpty() &&
                !TerraVitaApi.plant(l,far,BIRCH) && !TerraVitaApi.release(l,far,BIRCH,1) &&
                TerraVitaApi.flow(l,far).isEmpty() && TerraVitaApi.bees(l,far).isEmpty(),"unloaded");
        check(l.getChunkSource().getLoadedChunksCount()==loaded,"no chunk loads");
        invalid(()->TerraVitaApi.nearby(l,ROOT,65));
        invalid(()->TerraVitaApi.release(l,WATER,BIRCH,129));
        invalid(()->TerraVitaApi.feedColony(l,ROOT,Float.NaN));
        invalid(()->TerraVitaApi.changeHealth(l,ROOT,0,Float.POSITIVE_INFINITY));
        invalid(()->SoilApi.amendHabitat(l,SOIL,0,0,0,0,Float.NaN,0));
        invalid(()->new GrowthEvent(l,ROOT,BIRCH).setMultiplier(Double.NaN));
        check(l.getBiome(SOIL).is(net.minecraft.world.level.biome.Biomes.FOREST),"test fixture biome");
        tags(l);
        adopt(l);
        l.setBlock(SOIL,Blocks.CLAY.defaultBlockState(),2);
        check(TerraVitaApi.checkPlanting(l,SOIL,BIRCH)==PlantingResult.RESTRICTED_SITE,"restricted soil");
        check(!TerraVitaApi.plant(l,SOIL,BIRCH),"substrate filter");
        l.setBlock(SOIL,Blocks.CALCITE.defaultBlockState(),2);
        l.setBlock(HERB,Blocks.GRASS_BLOCK.defaultBlockState(),2);
        l.setBlock(WATER.below(),Blocks.STONE.defaultBlockState(),2);
        l.setBlock(WATER,Blocks.WATER.defaultBlockState(),2);
        var before=SoilApi.habitat(l,SOIL).orElseThrow();
        var metricId=ResourceLocation.parse("orchardcare:water_deficit");
        check(TerraVitaApi.metrics(l).get(metricId).scale()==1000,"mod meter scale");
        immutable(TerraVitaApi.metrics(l)::clear);
        check(TerraVitaApi.measure(l,SOIL,metricId).orElseThrow()==
                Math.round(Math.max(0,.6f-before.soil().moisture())*1000),"mod meter reading");
        check(TerraVitaApi.measure(l,SOIL,ResourceLocation.parse("soilconsumer:recursive")).orElseThrow()==42,
                "meter guard");
        check(TerraVitaApi.measure(l,SOIL,ResourceLocation.parse("terravita:soil.ph")).orElseThrow()==6800,
                "built-in scale");
        check(before.soil().pH()==6.8f && before.soil().nutrients()==.72f,"soil profile used");
        overrideClimate=true;
        try {
            var climate=SoilApi.habitat(l,SOIL).orElseThrow();
            check(climate.temperature()==22 && climate.soil().moisture()>before.soil().moisture(),"greenhouse and irrigation");
        } finally { overrideClimate=false; }
        check(TerraVitaApi.mayEdit(l,SOIL,HabitatEditEvent.Kind.SOIL),"unclaimed preflight");
        denySoil=true;
        try {
            check(!TerraVitaApi.mayEdit(l,SOIL,HabitatEditEvent.Kind.SOIL) &&
                    SoilApi.amend(l,SOIL,0,.1f,0).isEmpty(),"adapter denied");
        } finally { denySoil=false; }
        veto=true;
        try {
            check(SoilApi.amendHabitat(l,SOIL,.1f,.1f,0,.5f,.3f,1).isEmpty(),"far corner veto");
            check(TerraVitaApi.checkPlanting(l,SOIL,BIRCH)==PlantingResult.PROTECTED,"protected soil");
            check(!TerraVitaApi.plant(l,SOIL,BIRCH) && !TerraVitaApi.release(l,WATER,BIRCH,5),"plant and release veto");
        } finally { veto=false; }
        check(SoilApi.habitat(l,SOIL).orElseThrow().equals(before) && soilEvents+plantEvents+releaseEvents==0,
                "veto is atomic and silent");
        var after=SoilApi.amendHabitat(l,SOIL,.1f,.1f,.1f,.2f,.3f,1).orElseThrow();
        check(after.soil().pH()>before.soil().pH() && after.soil().moisture()>before.soil().moisture() &&
                after.groundwaterDepth()>before.groundwaterDepth() && after.succession()>before.succession() &&
                soilEvents==1,"six deltas and notification");
        check(!TerraVitaApi.plant(l,SOIL,ResourceLocation.parse("test:missing")),"unknown species");
        check(TerraVitaApi.checkPlanting(l,SOIL,BIRCH)==PlantingResult.READY && attempts==0,"read-only preflight");
        vetoSpecies=true;
        try {
            check(!TerraVitaApi.plant(l,SOIL,BIRCH) && l.getBlockState(ROOT).isAir() && plantEvents==0 &&
                    attempts==1 && SoilApi.habitat(l,SOIL).orElseThrow().equals(after),"species veto is atomic");
        } finally { vetoSpecies=false; }
        check(TerraVitaApi.plant(l,SOIL,BIRCH) && plantEvents==1 && attempts==2,"custom tree planted");
        check(TerraVitaApi.checkPlanting(l,SOIL,BIRCH)==PlantingResult.OCCUPIED,"occupied preflight");
        check(!TerraVitaApi.plant(l,SOIL,BIRCH),"occupied position");
        check(TerraVitaApi.plant(l,HERB,DAISY) && l.getBlockState(HERB.above()).is(Blocks.OXEYE_DAISY),"custom herb planted");
        check(TerraVitaApi.plantAt(l,ROOT).orElseThrow().stage()==Stage.SEEDLING,"seedling stage");
        check(TerraVitaApi.parts(l,ROOT).orElseThrow().stems().contains(ROOT),"owned block");
        check(TerraVitaApi.plantAt(l,ROOT).orElseThrow().tree().orElseThrow().crownWidth()==6,"crown limit applied");
        check(!TerraVitaApi.pollinate(l,ROOT),"cannot pollinate a seedling");
        check(TerraVitaApi.changeHealth(l,ROOT,.1f,0),"change health");
        check(TerraVitaApi.plantAt(l,ROOT).orElseThrow().health().disease()==.1f,"health snapshot");
        check(TerraVitaApi.changeHealth(l,ROOT,-.1f,0),"heal");
        check(TerraVitaApi.release(l,WATER,BIRCH,5) && releaseEvents==1,"release");
        check(TerraVitaApi.seedsAt(l,WATER).orElseThrow().count()==5,"seed count");
        var trail=TerraVitaApi.releases(l,WATER);
        check(trail.getFirst().balanced() && trail.getFirst().issued()==5,"journal");
        immutable(trail::clear);
        var plants=TerraVitaApi.nearby(l,ROOT,15);
        check(plants.getFirst().root().equals(ROOT) && plants.size()>=2,"radius and order");
        immutable(plants::clear);
        var chunk=TerraVitaApi.chunk(l,ROOT).orElseThrow();
        check(chunk.plants().get(ROOT).species().equals(BIRCH),"chunk read");
        immutable(chunk.plants()::clear);
        blockGrowth=true;
    }

    private static void verify(ServerLevel l,String step) {
        switch(step) {
            case "setup" -> setup(l);
            case "unblock" -> {
                check(growthAttempts>0 && growthSteps==0 && TerraVitaApi.plantAt(l,ROOT).orElseThrow()
                        .stage()==Stage.SEEDLING,"cancelled growth");
                blockGrowth=false;
            }
            case "grown" -> {
                var p=TerraVitaApi.plantAt(l,ROOT).orElseThrow();
                var parts=TerraVitaApi.parts(l,ROOT).orElseThrow();
                check(p.stage()==Stage.TREE && p.tree().orElseThrow().logs()>=4 && growthSteps>=4,"tree growth");
                check(l.getBlockState(ROOT).is(Blocks.BIRCH_LOG) && !parts.leaves().isEmpty(),"trunk and leaves");
                var q=parts.leaves().getFirst();
                check(l.getBlockState(q).is(Blocks.CHERRY_LEAVES) &&
                        TerraVitaApi.plantAt(l,q).orElseThrow().root().equals(ROOT),"custom leaf ownership");
                check(TerraVitaApi.pollinate(l,q) && TerraVitaApi.plantAt(l,ROOT).orElseThrow()
                        .health().pollinatedTicks()>0,"pollination through crown");
                check(TerraVitaApi.changeHealth(l,q,0,.15f) && TerraVitaApi.changeHealth(l,q,0,-.15f),"beetle treatment");
            }
            case "protected" -> {
                check(TerraVitaApi.chunk(l,ROOT).orElseThrow().protectedArea(),"protection flag");
                check(!TerraVitaApi.changeHealth(l,ROOT,.2f,0) && !TerraVitaApi.pollinate(l,ROOT) &&
                        SoilApi.amendHabitat(l,SOIL,.02f,0,0,0,.2f,0).isEmpty(),"protected edits");
            }
            case "adapter_failure" -> {
                brokenProtection=true;
                try {
                    check(!TerraVitaApi.mayEdit(l,SOIL,HabitatEditEvent.Kind.SOIL),"adapter exception fails closed");
                } finally { brokenProtection=false; }
                check(TerraVitaApi.status(l).orElseThrow().claimsLock() && !TerraVitaApi.mayEdit(l,ROOT,HabitatEditEvent.Kind.GROW)
                        && SoilApi.amend(l,SOIL,0,.02f,0).isEmpty(),"protected after adapter failure");
            }
            case "missing" -> {
                check(!TerraVitaApi.species(l).containsKey(BIRCH),"pack removed");
                var p=TerraVitaApi.plantAt(l,ROOT).orElseThrow();
                check(!p.available() && p.species().equals(BIRCH) && l.getBlockState(ROOT).is(Blocks.BIRCH_LOG),
                        "orphan data and blocks preserved");
                check(!TerraVitaApi.changeHealth(l,ROOT,.1f,0),"orphan withheld");
            }
            case "restored" -> {
                var p=TerraVitaApi.plantAt(l,ROOT).orElseThrow();
                check(p.available() && p.species().equals(BIRCH) && p.stage()==Stage.TREE,"recovered tree");
                check(TerraVitaApi.releases(l,WATER).getFirst().balanced(),"recovered seed journal");
                check(TerraVitaApi.parts(l,ROOT).orElseThrow().leaves().stream()
                        .anyMatch(q->l.getBlockState(q).is(Blocks.CHERRY_LEAVES)),"recovered leaf material");
            }
            case "tuned" -> {
                var cfg=TerraVitaApi.configuration(l).orElseThrow();
                check(revision==cfg.revision() && cfg.settings().get("trees.rootingTicks").value()==123,
                        "hot reload revision and effective settings");
                check(TerraVitaApi.species(l).get(BIRCH).minLight()==10,"layered species override");
                check(TerraVitaApi.species(l).get(BIRCH).size()==1.15,"unrelated data kept");
                check(!TerraVitaApi.species(l).get(DAISY).enabled() &&
                        TerraVitaApi.speciesFor(l,new ItemStack(Items.OXEYE_DAISY)).isEmpty(),"disabled species");
            }
            default -> throw new IllegalArgumentException(step);
        }
    }
    private static void registerCommands(RegisterCommandsEvent e) {
        var command=Commands.literal("extensioncheck").requires(s->s.hasPermission(4));
        for (String step:List.of("setup","unblock","grown","protected","missing","restored","tuned","adapter_failure"))
            command.then(Commands.literal(step).executes(c->{
                try {
                    verify(c.getSource().getLevel(),step);
                    c.getSource().sendSuccess(()->Component.literal("EXT_PASS "+step+" checks="+passed+
                            " revision="+revision+" attempts="+growthAttempts+" steps="+growthSteps),false);
                    return 1;
                } catch (AssertionError | RuntimeException ex) {
                    c.getSource().sendFailure(Component.literal("EXT_FAIL "+step+" "+ex));
                    ex.printStackTrace();
                    return 0;
                }
            }));
        e.getDispatcher().register(command);
    }
}
