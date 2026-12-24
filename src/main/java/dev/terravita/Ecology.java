package dev.terravita;

import java.nio.file.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.level.*;

final class Ecology {
    private static final ArrayDeque<BlockPos> strikes=new ArrayDeque<>();
    private record Cut(UUID player,BlockPos pos,long tick,int bonus) {}
    private static final Map<UUID,Cut> cuts=new HashMap<>();
    static long blocked;
    static void start(net.minecraft.server.MinecraftServer server) {
        Path root=server.getWorldPath(LevelResource.ROOT);
        TerraVita.beesOnly=Files.isRegularFile(root.resolve("terravita-bees-only"));
        TerraVita.active=true;
        strikes.clear(); cuts.clear();
        BeePopulation.lostTrees=BeePopulation.starved=BeePopulation.thinned=BeePopulation.strays=0;
        BeePopulation.recovered=BeePopulation.born=BeePopulation.swarms=BeePopulation.founded=0;
        blocked=Riverbed.eroded=Riverbed.transported=Riverbed.deposited=0;
        com.mojang.logging.LogUtils.getLogger().info("[TerraVita] enabled={} beesOnly={}",TerraVita.active,TerraVita.beesOnly);
    }
    static void placement(MobSpawnEvent.SpawnPlacementCheck e) {
        if (TerraVita.active && TerraVita.beesOnly && e.getEntityType()!=EntityType.BEE)
            e.setResult(MobSpawnEvent.SpawnPlacementCheck.Result.FAIL);
    }
    static void join(EntityJoinLevelEvent e) {
        if (!TerraVita.active || !(e.getLevel() instanceof ServerLevel l)) return;
        if (TerraVita.beesOnly && e.getEntity() instanceof Mob && !(e.getEntity() instanceof Bee)) {
            blocked++; e.setCanceled(true);
        }
        if (l.dimension()==Level.OVERWORLD && e.getEntity() instanceof LightningBolt &&
                !e.loadedFromDisk() && !TerraVita.paused && strikes.size()<64)
            strikes.add(e.getEntity().blockPosition());
    }
    static void global(ServerLevel l,long now) {
        if (!strikes.isEmpty()) Woodland.lightning(l,strikes.remove());
        if (Rule.NESTS.on() && TerraVita.beesOnly && now%20==0 && !l.players().isEmpty() && !SeedJournal.of(l).introduced)
            Wildlife.introduce(l,l.players().getFirst().blockPosition());
        if (now%100==0) cuts.values().removeIf(c->c.tick<now);
    }

    static void step(ServerLevel l,Patch p,long now) {
        Habitat h=p.habitat;
        if (!h.mulch.isEmpty()) ForestFloor.decay(l,h,now);
        if (!h.health.isEmpty() && now>=h.nextFire) {
            h.nextFire=now+20;
            for (var e:new ArrayList<>(h.health.entrySet()))
                if (e.getValue().fire!=0) Woodland.burn(l,e.getKey(),e.getValue(),now);
        }
        if (!h.wood.isEmpty() && now>=h.nextRot) {
            h.nextRot=now+60;
            var pos=Habitat.select(h.wood,h.rotten++);
            Woodland.decay(l,pos,h.wood.get(pos),now);
        }
        if (!h.hives.isEmpty() && now>=h.nextHive) {
            h.nextHive=now+200;
            var pos=Habitat.select(h.hives,h.hiveCursor++);
            Wildlife.forage(l,pos,h.hives.get(pos),now);
        }
        if (!h.sediment.isEmpty()) {
            var pos=Habitat.select(h.sediment,h.siltCursor++);
            Riverbed.move(l,pos,h.sediment.get(pos),now);
        }
    }

    static void placed(BlockEvent.EntityPlaceEvent e) {
        if (!TerraVita.active || !(e.getLevel() instanceof ServerLevel l) || l.dimension()!=Level.OVERWORLD ||
                e.getEntity()==null || Patch.loaded(l,e.getPos())==null) return;
        var block=l.getBlockState(e.getPos()).getBlock();
        if (!(block instanceof ForestBlocks.Seedling || block instanceof ForestBlocks.FallenLeaves))
            Habitat.edit(l,e.getPos()).placed.add(e.getPos().immutable());
    }

    static int yieldBonus(Patch.Plant tree,int size,Habitat.Vital vital) {
        if (Rule.LOG_BONUS.i()==0 || !tree.woody() || size<6 || vital!=null && (vital.fire!=0 || vital.beetles>.6)) return 0;
        return Math.clamp((int)Math.round((1+(size-6)/4.)*(1-.7*Math.pow(tree.ageFraction(),4))),1,Rule.LOG_BONUS.i());
    }
    static void beforeCut(BlockEvent.BreakEvent e) {
        if (!TerraVita.active || TerraVita.paused || !(e.getLevel() instanceof ServerLevel l) ||
                l.dimension()!=Level.OVERWORLD || e.getPlayer().isCreative()) return;
        BlockPos at=e.getPos().immutable();
        Patch patch=Patch.existing(Patch.loaded(l,at));
        if (patch==null || !Flora.owned(l,at,at)) return;
        Patch.Plant plant=patch.plants.get(at);
        if (plant==null || !plant.species().tree() || !e.getState().is(plant.species().stem())) return;
        int bonus=yieldBonus(plant,Woodland.logs(l,at,plant),patch.habitat.health.get(at));
        UUID id=e.getPlayer().getUUID();
        if (bonus>0) cuts.put(id,new Cut(id,at,l.getGameTime(),bonus));
    }
    static void drops(BlockDropsEvent e) {
        if (!(e.getLevel() instanceof ServerLevel l) || e.getBreaker()==null || l.dimension()!=Level.OVERWORLD) return;
        Cut cut=cuts.remove(e.getBreaker().getUUID());
        if (cut==null || !cut.pos.equals(e.getPos()) || cut.tick!=l.getGameTime()) return;
        for (var entity:e.getDrops()) if (entity.getItem().is(e.getState().getBlock().asItem())) {
            var stack=entity.getItem();
            stack.setCount(Math.min(stack.getMaxStackSize(),stack.getCount()+cut.bonus));
            break;
        }
    }
}
