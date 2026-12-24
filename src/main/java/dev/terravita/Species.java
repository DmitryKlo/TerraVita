package dev.terravita;

import dev.terravita.api.SoilSample;
import dev.terravita.api.TerraVitaApi.PlantingResult;
import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.neoforged.fml.ModList;

/**
 * Built-in forms define geometry and ecological defaults. Each additional species
 * has a namespaced id and a stable form, shared by every chunk that refers to it.
 * Reloading swaps immutable profiles rather than rewriting living plants.
 */
final class Species {
    enum Vector { STREAM, WIND, ANIMAL, LOCAL }
    record Traits(float resistance,int low,int high,float phMin,float phMax,Vector vector,int mature,int age) {}
    enum Form {
        OAK("oak_log","oak_leaves","oak_sapling",.25,.24,8),
        BIRCH("birch_log","birch_leaves","birch_sapling",.22,.19,10),
        SPRUCE("spruce_log","spruce_leaves","spruce_sapling",.21,.18,7),
        ACACIA("acacia_log","acacia_leaves","acacia_sapling",.10,.16,11),
        DARK_OAK("dark_oak_log","dark_oak_leaves","dark_oak_sapling",.26,.32,6),
        JUNGLE("jungle_log","jungle_leaves","jungle_sapling",.32,.31,9),
        CHERRY("cherry_log","cherry_leaves","cherry_sapling",.24,.34,10),
        MANGROVE("mangrove_log","mangrove_leaves","mangrove_propagule",.49,.22,8),
        AZALEA("oak_log","azalea_leaves","azalea",.30,.31,7),
        AUTUMNAL_OAK("oak_log","nomansland:autumnal_oak_leaves","nomansland:autumnal_oak_sapling",.24,.27,8),
        YELLOW_BIRCH("birch_log","nomansland:yellow_birch_leaves","nomansland:yellow_birch_sapling",.21,.21,9),
        PALE_CHERRY("cherry_log","nomansland:pale_cherry_leaves","nomansland:pale_cherry_sapling",.23,.32,10),
        WALNUT("nomansland:walnut_log","nomansland:walnut_leaves","nomansland:walnut_sapling",.27,.35,9),
        CYPRESS("goodending:cypress_log","goodending:cypress_leaves","goodending:cypress_sapling",.41,.21,7),
        WILLOW("oak_log","oak_leaves","oak_sapling",.49,.25,10),
        ALDER("dark_oak_log","birch_leaves","birch_sapling",.45,.29,7),
        SEDGE("fern",.48,.12,7),
        CEDAR("nomansland:pine_log","nomansland:pine_leaves","nomansland:pine_sapling",.23,.21,8),
        MAPLE("nomansland:maple_log","nomansland:maple_leaves","nomansland:maple_sapling",.31,.46,9),
        RED_MAPLE("nomansland:maple_log","nomansland:red_maple_leaves","nomansland:red_maple_sapling",.39,.39,8),
        SPROUTS("nomansland:grass_sprouts",.23,.12,7),
        OAT_GRASS("nomansland:oat_grass",.29,.33,10),
        DRIED_GRASS("nomansland:dried_grass",.04,.08,10),
        FROSTED_GRASS("nomansland:frosted_grass",.20,.12,7),
        BEACHGRASS("nomansland:short_beachgrass",.13,.05,9),
        TALL_BEACHGRASS("nomansland:tall_beachgrass",.20,.09,10),
        CLOVER("nomansland:clover_patch",.33,.26,8),
        IVY("nomansland:ground_ivy",.38,.25,5),
        REEDS("nomansland:reeds",.57,.12,9),
        CATTAIL("nomansland:cattail",.58,.14,9);

        final String trunk, crown, item;
        final double water, food;
        final int light;
        Form(String plant, double water,double food,int light) {
            this(null,plant,plant,water,food,light);
        }
        Form(String trunk,String crown,String item,double water,double food,int light) {
            this.trunk=trunk; this.crown=crown; this.item=item;
            this.water=water; this.food=food; this.light=light;
        }

        Traits traits() {
            return switch(this) {
                case OAK->new Traits(.62f,-16,38,4.3f,8,Vector.ANIMAL,12,310);
                case BIRCH->new Traits(.44f,-23,32,4.1f,7.7f,Vector.WIND,7,164);
                case SPRUCE->new Traits(.53f,-30,25,3.8f,7.6f,Vector.WIND,15,360);
                case ACACIA->new Traits(.72f,-6,47,4.2f,8.7f,Vector.ANIMAL,8,195);
                case DARK_OAK->new Traits(.68f,-14,34,4.5f,7.8f,Vector.ANIMAL,14,370);
                case JUNGLE->new Traits(.50f,3,46,4.1f,8,Vector.ANIMAL,11,225);
                case CHERRY->new Traits(.39f,-16,34,5.0f,8,Vector.ANIMAL,8,160);
                case MANGROVE->new Traits(.78f,1,44,4.6f,8.6f,Vector.STREAM,10,245);
                case AZALEA->new Traits(.56f,-10,34,4.1f,7.1f,Vector.LOCAL,6,150);
                case AUTUMNAL_OAK->new Traits(.55f,-17,34,4.6f,8.1f,Vector.ANIMAL,12,290);
                case YELLOW_BIRCH->new Traits(.46f,-24,31,4.3f,7.6f,Vector.WIND,8,182);
                case PALE_CHERRY->new Traits(.45f,-15,33,4.8f,8,Vector.ANIMAL,8,170);
                case WALNUT->new Traits(.54f,-13,38,5,8.2f,Vector.ANIMAL,14,285);
                case CYPRESS->new Traits(.73f,-7,42,4.1f,8,Vector.STREAM,14,385);
                case WILLOW->new Traits(.47f,-10,36,4.6f,8,Vector.STREAM,6,134);
                case ALDER->new Traits(.72f,-12,32,4,8,Vector.STREAM,10,202);
                case CEDAR->new Traits(.64f,-28,25,4.4f,7.5f,Vector.ANIMAL,15,375);
                case MAPLE->new Traits(.52f,-18,33,5,8,Vector.WIND,11,260);
                case RED_MAPLE->new Traits(.57f,-16,31,4.3f,7.3f,Vector.WIND,9,225);
                case SEDGE->new Traits(.67f,-9,36,4,8.2f,Vector.STREAM,2,19);
                case SPROUTS->new Traits(.32f,0,36,5,8,Vector.LOCAL,1,9);
                case OAT_GRASS->new Traits(.58f,-4,34,5,8,Vector.WIND,3,24);
                case DRIED_GRASS->new Traits(.74f,-3,55,5.4f,8.5f,Vector.WIND,2,28);
                case FROSTED_GRASS->new Traits(.84f,-36,15,4,8,Vector.WIND,3,31);
                case BEACHGRASS->new Traits(.61f,-5,45,5.2f,8.6f,Vector.STREAM,2,20);
                case TALL_BEACHGRASS->new Traits(.66f,-5,45,5.2f,8.6f,Vector.STREAM,4,25);
                case CLOVER->new Traits(.39f,-1,33,5.5f,8,Vector.ANIMAL,2,15);
                case IVY->new Traits(.51f,-3,30,4.5f,8,Vector.LOCAL,3,29);
                case REEDS->new Traits(.68f,-6,40,4.8f,8.4f,Vector.STREAM,4,35);
                case CATTAIL->new Traits(.78f,-8,38,4.8f,8.4f,Vector.STREAM,3,32);
            };
        }

        boolean flowers(Waters.Season season) {
            if (season==Waters.Season.ANY) return true;
            return switch (this) {
                case CEDAR, ALDER, SPRUCE, WALNUT, CYPRESS -> season==Waters.Season.AUTUMN;
                case WILLOW, MAPLE, RED_MAPLE, CHERRY, PALE_CHERRY, AZALEA -> season==Waters.Season.SPRING;
                case FROSTED_GRASS -> season==Waters.Season.WINTER;
                default -> season==Waters.Season.SPRING || season==Waters.Season.SUMMER;
            };
        }
    }

    private static final Map<String,Species> BUILTINS=new LinkedHashMap<>();
    // Chunk deserialization can run on a worker, before a pack is available.
    // A live plant, seed lot or compiled profile keeps its identity strongly
    // reachable. Rejected candidates must not accumulate for a server's lifetime.
    private static final Map<String,WeakReference<Species>> CUSTOM=new WeakHashMap<>();
    static final Species OAK=builtin(Form.OAK);
    static final Species BIRCH=builtin(Form.BIRCH);
    static final Species SPRUCE=builtin(Form.SPRUCE);
    static final Species ACACIA=builtin(Form.ACACIA);
    static final Species DARK_OAK=builtin(Form.DARK_OAK);
    static final Species JUNGLE=builtin(Form.JUNGLE);
    static final Species CHERRY=builtin(Form.CHERRY);
    static final Species MANGROVE=builtin(Form.MANGROVE);
    static final Species AZALEA=builtin(Form.AZALEA);
    static final Species AUTUMNAL_OAK=builtin(Form.AUTUMNAL_OAK);
    static final Species YELLOW_BIRCH=builtin(Form.YELLOW_BIRCH);
    static final Species PALE_CHERRY=builtin(Form.PALE_CHERRY);
    static final Species WALNUT=builtin(Form.WALNUT);
    static final Species CYPRESS=builtin(Form.CYPRESS);
    static final Species WILLOW=builtin(Form.WILLOW);
    static final Species ALDER=builtin(Form.ALDER);
    static final Species SEDGE=builtin(Form.SEDGE);
    static final Species CEDAR=builtin(Form.CEDAR);
    static final Species MAPLE=builtin(Form.MAPLE);
    static final Species RED_MAPLE=builtin(Form.RED_MAPLE);
    static final Species SPROUTS=builtin(Form.SPROUTS);
    static final Species OAT_GRASS=builtin(Form.OAT_GRASS);
    static final Species DRIED_GRASS=builtin(Form.DRIED_GRASS);
    static final Species FROSTED_GRASS=builtin(Form.FROSTED_GRASS);
    static final Species BEACHGRASS=builtin(Form.BEACHGRASS);
    static final Species TALL_BEACHGRASS=builtin(Form.TALL_BEACHGRASS);
    static final Species CLOVER=builtin(Form.CLOVER);
    static final Species IVY=builtin(Form.IVY);
    static final Species REEDS=builtin(Form.REEDS);
    static final Species CATTAIL=builtin(Form.CATTAIL);

    final Form form;
    final ResourceLocation key;
    private final String stored;
    final Profile defaults;
    private Species(ResourceLocation key,Form form,String stored) {
        this.key=key;
        this.form=form;
        this.stored=stored;
        this.defaults=Profile.defaults(form);
    }

    private static Species builtin(Form form) {
        var id=ResourceLocation.fromNamespaceAndPath("terravita",form.name().toLowerCase(Locale.ROOT));
        var s=new Species(id,form,form.name());
        BUILTINS.put(form.name(),s);
        return s;
    }

    static synchronized Species custom(ResourceLocation key,Form form) {
        // Include the shape in persisted keys. A replacement pack cannot turn
        // an old tree into an herb by reusing its id with another template.
        String name=key+"#"+form.name();
        var previous=CUSTOM.get(name);
        var current=previous==null?null:previous.get();
        if (current!=null) return current;
        var species=new Species(key,form,name);
        CUSTOM.remove(name);
        CUSTOM.put(name,new WeakReference<>(species));
        return species;
    }

    static synchronized void clearCustom() { CUSTOM.clear(); }
    static Species valueOf(String stored) {
        Species s=BUILTINS.get(stored);
        if (s!=null) return s;
        int sep=stored.indexOf('#');
        if (sep<1) throw new IllegalArgumentException("Unknown species "+stored);
        return custom(ResourceLocation.parse(stored.substring(0,sep)),Form.valueOf(stored.substring(sep+1)));
    }
    static Species[] values() { return BUILTINS.values().toArray(Species[]::new); }
    static Collection<Species> all() { return Rules.current().profiles().keySet(); }
    boolean custom() { return stored.indexOf('#')>=0; }
    String name() { return stored; }
    String id() { return custom()?key.toString():key.getPath(); }
    @Override public String toString() { return stored; }
    Species base() { return valueOf(form.name()); }
    boolean tree() { return form.trunk!=null; }
    static boolean nml() { return ModList.get().isLoaded("nomansland"); }
    static Block lookup(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElse(Blocks.AIR);
    }
    record Material(Block stem,Block foliage) {}
    Block stem() {
        var material=Rules.current().materials().get(this);
        return material==null?stem(profile()):material.stem;
    }
    Block stem(Profile profile) {
        if (!tree()) return Blocks.AIR;
        Block override=profile.stem();
        if (override!=null) return override;
        return form==Form.WILLOW && nml() ? lookup("nomansland:willow_log") : lookup(form.trunk);
    }
    Block foliage() {
        var material=Rules.current().materials().get(this);
        return material==null?foliage(profile()):material.foliage;
    }
    Block foliage(Profile profile) {
        Block override=profile.foliage();
        if (override!=null) return override;
        return form==Form.WILLOW && nml() ? lookup("nomansland:willow_leaves") : lookup(form.crown);
    }
    Block sapling() {
        var block=ForestBlocks.SAPLINGS.get(base());
        return (block==null ? ForestBlocks.SAPLINGS.get(OAK) : block).get();
    }
    boolean installed() {
        if (custom()) return Rules.current().profiles().containsKey(this);
        var ns=ResourceLocation.parse(form.crown).getNamespace();
        return ns.equals("minecraft") || ModList.get().isLoaded(ns);
    }
    boolean available() {
        return Rules.current().materials().containsKey(this);
    }
    boolean plantable() { return available() && profile().enabled(); }

    boolean accepts(ServerLevel level,BlockPos soil) {
        return plantable() && Patch.loaded(level,soil)!=null && profile().placement().accepts(level,soil);
    }

    static Species fromItem(ItemStack stack) {
        var ours=ForestBlocks.species(stack);
        if (ours!=null) return ours.plantable()?ours:null;
        var item=BuiltInRegistries.ITEM.getKey(stack.getItem());
        Species mapped=Rules.current().items().get(item);
        if (mapped!=null) return mapped.plantable()?mapped:null;
        String id=item.toString();
        if (id.equals("nomansland:pine_nuts") && CEDAR.plantable()) return CEDAR;
        if (id.equals("nomansland:willow_sapling") && WILLOW.plantable()) return WILLOW;
        for (Species s:BUILTINS.values())
            if (ResourceLocation.parse(s.form.item).equals(item) && s.plantable()) return s;
        return null;
    }

    record Shape(double height,double branching,int minCrown,int maxCrown) {
        static final Shape DEFAULT=new Shape(1,1,3,TreeSize.MAX_WIDTH);
    }

    record Profile(Traits traits,double water,double food,int light,boolean evergreen,
                   Set<Waters.Season> flowers,boolean nectar,boolean enabled,boolean pioneer,
                   boolean natural,double growth,double size,double seeds,Block stem,Block foliage,
                   Shape shape,Placement placement) {
        static Profile defaults(Form f) {
            var flowers=EnumSet.noneOf(Waters.Season.class);
            for (var when:Waters.Season.values())
                if (when!=Waters.Season.ANY && f.flowers(when)) flowers.add(when);
            boolean nectar=switch(f) {
                case WILLOW, MAPLE, RED_MAPLE, CLOVER, IVY, CHERRY, PALE_CHERRY, ACACIA, AZALEA, MANGROVE -> true;
                default -> false;
            };
            return new Profile(f.traits(),f.water,f.food,f.light,f==Form.SPRUCE || f==Form.CEDAR,
                    Set.copyOf(flowers),nectar,true,true,
                    f.trunk!=null && f!=Form.ALDER && (f!=Form.WILLOW || nml()),
                    1,1,1,null,null,Shape.DEFAULT,Placement.ANY);
        }
    }
    Profile profile() { return Rules.current().profiles().getOrDefault(this,defaults); }
    Traits traits() { return profile().traits(); }
    double water() { return profile().water(); }
    double food() { return profile().food(); }
    int light() { return profile().light(); }
    boolean evergreen() { return profile().evergreen(); }
    boolean flowers(Waters.Season when) {
        return when==Waters.Season.ANY || profile().flowers().contains(when);
    }

    PlantingResult site(ServerLevel level, BlockPos ground, SoilSample soil) {
        if (!available()) return PlantingResult.UNAVAILABLE;
        if (soil==null || level.getBlockState(ground).is(Blocks.FARMLAND)) return PlantingResult.UNSUPPORTED_SOIL;
        if (soil.pH()<traits().phMin || soil.pH()>traits().phMax) return PlantingResult.ACIDITY;
        if (soil.flooded()) return PlantingResult.FLOODED;
        if (soil.moisture()<water()) return PlantingResult.DRY;
        if (soil.nutrients()<food()) return PlantingResult.NUTRIENTS;
        if (level.getBrightness(LightLayer.SKY,ground.above())<light()) return PlantingResult.LIGHT;
        if (soil.drainage()>.85 && tree()) return PlantingResult.DRAINAGE;
        if (form==Form.CEDAR && soil.moisture()>.81) return PlantingResult.TOO_WET;
        if (form==Form.CEDAR && level.getBiome(ground).value().getBaseTemperature()>1)
            return PlantingResult.TOO_WARM;
        if (form==Form.MAPLE && soil.moisture()>.85) return PlantingResult.TOO_WET;
        if (form==Form.DRIED_GRASS && soil.moisture()>.43) return PlantingResult.TOO_WET;
        if (form==Form.FROSTED_GRASS && Waters.season(level)!=Waters.Season.WINTER &&
                level.getBiome(ground).value().getBaseTemperature()>.2) return PlantingResult.TOO_WARM;
        if ((form==Form.BEACHGRASS || form==Form.TALL_BEACHGRASS) && !level.getBlockState(ground).is(BlockTags.SAND))
            return PlantingResult.NEEDS_SAND;
        return PlantingResult.READY;
    }

    // Herbs retain their native single or double block shapes.
    Map<BlockPos,BlockState> herb(BlockPos root) {
        if (tree()) throw new IllegalArgumentException("Not an herb: "+id());
        var state=foliage().defaultBlockState();
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF))
            return Map.of(root,state,root.above(),state.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF,DoubleBlockHalf.UPPER));
        return Map.of(root,state);
    }
}
