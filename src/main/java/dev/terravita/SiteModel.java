package dev.terravita;

import dev.terravita.api.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.LightLayer;

final class SiteModel {
    record Climate(float temp,int light,float density,float canopy,Habitat.Site site,boolean raining,float moistureOffset) {}
    static float clamp(double f) { return (float)Math.clamp(f,0,1); }

    static Climate sense(ServerLevel level,BlockPos pos,Soils.Ground ground,Soils.Shore shore) {
        long now=level.getGameTime();
        Habitat h=Habitat.read(level,pos);
        Habitat.Site prior=h==null?null:h.sites.get(Soils.cell(pos));
        float[] cover={0,0};
        Habitat.visit(level,pos.above(),9,(root,p)->{
            if (root.equals(pos.above())) return;
            double weight=1-Math.sqrt(root.distSqr(pos.above()))/10;
            cover[0]+=weight*(p.species().tree()?.27:.15);
            if (p.species().tree()) cover[1]+=weight*p.shade();
        });
        float density=clamp(cover[0]),canopy=clamp(cover[1]);
        int light=level.getBrightness(LightLayer.SKY,pos.above());
        Waters.Season season=Waters.season(level);
        var biome=level.getBiome(pos);
        float temp=biome.value().getBaseTemperature()*20+3+Rule.TEMP_OFFSET.f()
            - Math.max(0,pos.getY()-level.getSeaLevel())*Rule.LAPSE.f() - canopy*2
            +switch(season) { case WINTER->-12;case AUTUMN->-3;case SUMMER->5;default->0; };
        boolean rain=level.isRainingAt(pos.above());
        float irrigation=0;
        var overrides=Rules.current().biomes();
        if (!overrides.isEmpty()) {
            var climate=biome.unwrapKey().map(k->overrides.get(k.location())).orElse(null);
            if (climate!=null) {
                temp+=climate.temperatureOffset();
                irrigation=climate.moistureOffset();
            }
        }
        if (Integrations.hasClimate()) {
            var adjusted=Integrations.climate(level,pos,temp,rain,irrigation);
            temp=adjusted.temperature();
            rain=adjusted.raining();
            irrigation=adjusted.moistureOffset();
        }
        // Search the local column for water under solid soil, then estimate the
        // capillary fringe from bank elevation, permeability and precipitation.
        float target=5+ground.drainage()*10+Math.max(0,temp-15)*.09f;
        for (int i=1;i<=24 && pos.getY()-i>=level.getMinBuildHeight();i++) {
            if (level.getFluidState(pos.below(i)).is(FluidTags.WATER)) { target=i; break; }
        }
        if (shore.water()!=null) target=Math.min(target,(float)Math.max(0,
                pos.getY()-shore.water().getY()+shore.distance()*(.18+.32*ground.drainage())));
        target=Math.max(0,target-(rain?2.8f:0)-(season==Waters.Season.SPRING?.5f:0));
        double days=prior==null?0:Math.clamp((now-prior.time())/24000.,0,30);
        float table=prior==null?target:(float)(target+(prior.waterTable()-target)*Math.exp(-days*1.6));
        float ph=prior==null?ground.ph():(float)(ground.ph()+(prior.ph()-ground.ph())*Math.exp(-days*Rule.PH_RATE.d()));
        float progress=prior==null?0:prior.progress();
        progress=clamp(progress+days*Rule.SUCCESSION.d()*((.015+.028*canopy+.012*density)*(temp>0?1:.2)));
        return new Climate(temp,light,density,canopy,new Habitat.Site(table,ph,progress,now,prior==null?0:prior.disturbance()),rain,irrigation);
    }

    static void change(ServerLevel l,BlockPos pos,float ph,float progress,boolean reset) {
        var state=Soils.ground(l.getBlockState(pos));
        if (state==null || !Soils.editable(l,pos)) return;
        var site=sense(l,pos,state,Soils.shore(l,pos)).site;
        Habitat.edit(l,pos).sites.put(Soils.cell(pos),new Habitat.Site(site.waterTable(),
                Math.clamp(site.ph()+ph,3.5f,8.7f),reset?0:clamp(site.progress()+progress),
                l.getGameTime(),reset?l.getGameTime():site.disturbance()));
    }

    static String community(float progress,float canopy) {
        if (progress<.18) return "пионеры";
        if (progress<.47) return "луговая";
        if (progress<.75 || canopy<.18) return "редколесье";
        return "сомкнутый лес";
    }
}
