package dev.terravita;

import dev.terravita.api.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

public final class Soils {
    private Soils() {}
    record Ground(float drainage, float food, float humus, float ph) {}
    record Shore(BlockPos water, double distance, boolean spray) {}
    private static final Ground SAND = new Ground(.91f,.14f,.07f,7.3f);
    private static final Ground SILT = new Ground(.24f,.73f,.56f,6.7f);
    private static final Ground LOAM = new Ground(.54f,.63f,.46f,6.5f);
    private static final Ground LITTER = new Ground(.46f,.49f,.74f,5.6f);

    static Ground ground(BlockState s) {
        var override=Rules.current().soils().get(s.getBlock());
        return override!=null ? override : baseline(s);
    }
    static Ground baseline(BlockState s) {
        if (s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL)) return SAND;
        if (s.is(Blocks.CLAY) || s.is(Blocks.MUD) || s.is(Blocks.MUDDY_MANGROVE_ROOTS)) return SILT;
        if (s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM)) return LITTER;
        if (s.is(Blocks.FARMLAND) || s.is(BlockTags.DIRT)) return LOAM;
        return switch (BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString()) {
            case "nomansland:silt", "nomansland:coarse_silt" -> SILT;
            default -> null;
        };
    }

    static BlockPos cell(BlockPos p) {
        return dev.terravita.api.SoilApi.cell(p);
    }

    // Probe only a shallow band near ground, never a column at sea level by assumption.
    static Shore shore(ServerLevel level, BlockPos p) {
        double best = 64;
        BlockPos nearest = null;
        boolean spray = false;
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        for (int dx=-6; dx<=6; dx++) for (int dz=-6; dz<=6; dz++) {
            int horizontal = dx*dx + dz*dz;
            if (horizontal > 36) continue;
            q.setWithOffset(p,dx,0,dz);
            LevelChunk chunk = Patch.loaded(level,q);
            if (chunk == null) continue;
            for (int dy=1; dy>=-3; dy--) {
                q.setWithOffset(p,dx,dy,dz);
                if (!Waters.water(chunk.getBlockState(q))) continue;
                if (horizontal <= 16 && chunk.getBlockState(q).getFluidState().is(net.minecraft.world.level.material.Fluids.FLOWING_WATER)
                        && Waters.water(chunk.getBlockState(q.above(2)))) spray = true;
                double dist = horizontal + 3 * dy * dy;
                if (dist < best && Waters.open(level,q)) {
                    nearest = q.immutable();
                    best = dist;
                }
                break;
            }
        }
        return new Shore(nearest, Math.sqrt(best), spray);
    }

    private static float unit(double n) { return (float)Math.clamp(n,0,1); }

    private static HabitatSample evaluate(ServerLevel level, BlockPos pos, BlockState state, Ground ground,
                                       Shore shore, Patch.Cell prior) {
        long now = level.getGameTime();
        var climate=SiteModel.sense(level,pos,ground,shore);
        boolean wet = level.getBlockState(pos.above()).getFluidState().is(FluidTags.WATER);
        double rain = climate.raining() ? Rule.RAIN.d() : 0;
        double supply = Math.max(0, 1 - shore.distance/7);
        double shade = 1 - level.getBrightness(net.minecraft.world.level.LightLayer.SKY,pos.above()) / 15.;
        double equilibrium = .19 + .22 * (1-ground.drainage) + .64 * supply + rain + shade*.08
                + (shore.spray ? .11 : 0) - Math.max(0,climate.temp()-20)*.006
                + .12*Math.max(0,1-climate.site().waterTable()/4) - .085*climate.density()+climate.moistureOffset();
        if (state.is(Blocks.FARMLAND))
            equilibrium = Math.max(equilibrium,.14 + state.getValue(FarmBlock.MOISTURE)*.095);
        float moisture = unit(equilibrium);
        float food = ground.food, humus = ground.humus;
        if (prior != null) {
            double days = Math.max(0, now-prior.tick())/24000.;
            double dryRate = 0.65 + 2*ground.drainage;
            moisture = unit(moisture + (prior.moisture()-moisture)*Math.exp(-days*dryRate));
            double decomposed = prior.humus() * (1 - Math.exp(-days*Rule.DECOMPOSE.d()));
            humus = unit(prior.humus()-decomposed);
            food = unit(prior.nutrients()+decomposed*Rule.MINERALIZE.d());
        }
        if (wet) moisture = 1;
        float ph = climate.site().ph();
        float quality = unit((.6*food + .25*humus + .15*(1-Math.abs(ph-6.5)/3))
                * (wet ? .1 : 1 - Math.abs(moisture-.62)*1.25));
        SoilSample soil = new SoilSample(quality,moisture,food,humus,ph,ground.drainage,wet,
                shore.water == null ? SoilSample.NO_WATER : pos.getY()-shore.water.getY(),now);
        float progress=climate.site().progress();
        return new HabitatSample(soil,climate.temp(),climate.light(),climate.site().waterTable(),
                climate.density(),climate.canopy(),progress,SiteModel.community(progress,climate.canopy()));
    }

    public static Optional<SoilSample> read(ServerLevel level, BlockPos pos) {
        return habitat(level,pos).map(HabitatSample::soil);
    }

    public static Optional<HabitatSample> habitat(ServerLevel level, BlockPos pos) {
        if (!EcosystemBridge.ready(level)) return Optional.empty();
        LevelChunk chunk = Patch.loaded(level,pos);
        if (chunk == null) return Optional.empty();
        BlockState state = chunk.getBlockState(pos);
        Ground g = ground(state);
        if (g == null) return Optional.empty();
        Patch data = Patch.existing(chunk);
        return Optional.of(evaluate(level,pos,state,g,shore(level,pos),
                data == null ? null : data.soil.get(cell(pos))));
    }

    // The sixteen positions can straddle a protection boundary inside one chunk.
    static boolean editable(ServerLevel level,BlockPos pos) {
        var key=cell(pos);
        for (int x=0;x<4;x++) for (int z=0;z<4;z++)
            if (!TerraVita.allowed(level,key.offset(x,0,z),HabitatEditEvent.Kind.SOIL)) return false;
        return true;
    }

    public static Optional<SoilSample> amend(ServerLevel level, BlockPos pos, float water, float food, float humus) {
        return amendHabitat(level,pos,water,food,humus,0,0,0).map(HabitatSample::soil);
    }

    public static Optional<HabitatSample> amendHabitat(ServerLevel level,BlockPos pos,float water,float food,
            float humus,float ph,float succession,float depth) {
        if (!Float.isFinite(ph) || !Float.isFinite(succession) || !Float.isFinite(depth)
                || Math.abs(ph)>14 || Math.abs(succession)>1 || Math.abs(depth)>64)
            throw new IllegalArgumentException("Expected finite habitat deltas up to 14 pH, 1 succession, 64 blocks");
        if (!Float.isFinite(water) || !Float.isFinite(food) || !Float.isFinite(humus)
                || Math.abs(water)>1 || Math.abs(food)>1 || Math.abs(humus)>1)
            throw new IllegalArgumentException("Expected finite soil deltas in [-1, 1]");
        if (Callbacks.dispatching()) return Optional.empty();
        HabitatSample info=habitat(level,pos).orElse(null);
        SoilSample s=info==null?null:info.soil();
        if (s == null || water < -s.moisture() || food < -s.nutrients() || humus < -s.organicMatter()
                || (s.flooded() && water < 0)) return Optional.empty();
        if (!editable(level,pos)) return Optional.empty();
        BlockPos key=cell(pos);
        var sites=Habitat.edit(level,pos).sites;
        var previous=sites.get(key);
        sites.put(key,new Habitat.Site(Math.clamp(info.groundwaterDepth()+depth,0,64),
                Math.clamp(s.pH()+ph,3.5f,8.7f),unit(info.succession()+succession),s.gameTick(),
                previous==null?0:previous.disturbance()));
        Patch.edit(Patch.loaded(level,pos)).soil.put(key,new Patch.Cell(unit(s.moisture()+water),
                unit(s.nutrients()+food),unit(s.organicMatter()+humus),s.gameTick()));
        var after=habitat(level,pos);
        after.ifPresent(result->Callbacks.post(new SoilChangedEvent(level,pos,info,result)));
        return after;
    }
}
