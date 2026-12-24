package dev.terravita.api;

import dev.terravita.EcosystemBridge;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Server-thread integration API. All queries are snapshots of the active Overworld.
 * Missing data returns an empty result. Queries never request chunks. Keep ids,
 * not snapshots, between ticks. For soil, see {@link SoilApi}.
 */
public final class TerraVitaApi {
    public static final int VERSION=1;
    private TerraVitaApi() {}

    public enum Season { SPRING, SUMMER, AUTUMN, WINTER }
    public enum Dispersal { STREAM, WIND, ANIMAL, LOCAL }
    public enum Stage { SEEDLING, TREE, SPROUT, YOUNG, MATURE, SENESCENT }
    public enum PlantingResult {
        READY, UNAVAILABLE, UNKNOWN_SPECIES, DISABLED, RESTRICTED_SITE, OCCUPIED, PROTECTED,
        CAPACITY, COMPETITION, UNSUPPORTED_SOIL, ACIDITY, FLOODED, DRY, NUTRIENTS, LIGHT,
        DRAINAGE, TOO_WET, TOO_WARM, NEEDS_SAND
    }
    public enum ValueType { BOOLEAN, INTEGER, DECIMAL }

    /** Divide an integer reading by scale to get a value in the stated unit. */
    public record Metric(int scale,String unit) {
        public Metric {
            if (scale<1 || unit==null || unit.isBlank() || unit.length()>48)
                throw new IllegalArgumentException("Expected a positive scale and a short unit");
        }
    }

    /** Numeric values for a boolean are 0 and 1. */
    public record Setting(ValueType type,double value,double defaultValue,double min,double max) {}
    public record Substrate(float drainage,float nutrients,float organicMatter,float pH) {}
    /** Applied to the habitat model before providers. Does not change global weather. */
    public record BiomeClimate(float temperatureOffset,float moistureOffset) {}
    public record Configuration(long revision,List<String> sources,Map<String,Setting> settings,
                                Map<ResourceLocation,ResourceLocation> plantingItems,
                                Map<ResourceLocation,Substrate> soilOverrides,
                                Map<ResourceLocation,BiomeClimate> biomeOverrides) {
        public Configuration {
            sources=List.copyOf(sources);
            settings=Map.copyOf(settings);
            plantingItems=Map.copyOf(plantingItems);
            soilOverrides=Map.copyOf(soilOverrides);
            biomeOverrides=Map.copyOf(biomeOverrides);
        }
    }
    public record Establishment(Set<String> biomes,Set<String> excludeBiomes,Set<String> substrates) {
        public Establishment {
            biomes=Set.copyOf(biomes); excludeBiomes=Set.copyOf(excludeBiomes); substrates=Set.copyOf(substrates);
        }
    }
    public record Architecture(double height,double branching,int minCrown,int maxCrown) {}
    public record SpeciesInfo(ResourceLocation id,ResourceLocation template,Optional<ResourceLocation> stem,
                              ResourceLocation foliage,boolean enabled,boolean evergreen,boolean pioneer,
                              boolean natural,boolean nectar,Set<Season> flowering,Dispersal dispersal,
                              double minMoisture,double minNutrients,int minLight,int minTemperature,
                              int maxTemperature,float minPh,float maxPh,float resistance,
                              int maturityDays,int lifespanDays,double growthRate,double size,double seedChance,
                              Establishment sites,Optional<Architecture> architecture) {
        public SpeciesInfo { flowering=Set.copyOf(flowering); }
    }
    public record Calendar(Season season,float progress,int day,int dayLength,int yearTick,int yearLength,
                           String phase,boolean sereneSeasons,boolean locked,int speed) {}
    public record Status(long gameTick,int loadedChunks,boolean paused,boolean claimsLock,boolean beesOnly,
                         long seedReleases,long germinations,long seedLosses,long eroded,long transported,
                         long deposited,long woodGrowth,long leafFall,long leafReturn,long revision) {}
    public record Health(float disease,float beetles,long stressTicks,long burningTicks,
                         long pollinatedTicks,long grazedTicks) {}
    public record Tree(boolean natural,boolean giant,int logs,int liveLeaves,int dormantLeaves,
                       int blockLimit,int woodLimit,int targetHeight,int crownWidth,int trunkWidth,
                       int buds,float energy,long nextGrowthTick) {}
    /** The root is the lowest plant block. Soil can be below exposed roots. */
    public record Plant(BlockPos root,BlockPos soil,ResourceLocation species,Stage stage,long ageTicks,
                        int lifespanDays,boolean flowering,boolean covered,boolean available,Health health,
                        Optional<Tree> tree) {}
    /** Positions still owned by this plant in loaded chunks. Dormant sites are reservations. */
    public record Parts(List<BlockPos> stems,List<BlockPos> leaves,List<BlockPos> dormantSites) {
        public Parts { stems=List.copyOf(stems); leaves=List.copyOf(leaves); dormantSites=List.copyOf(dormantSites); }
    }
    public record Seeds(ResourceLocation species,BlockPos origin,long releasedAt,long ageTicks,int count,boolean ashore) {}
    public record Release(ResourceLocation species,long releasedAt,int issued,int water,int waiting,
                          int bank,int sprouted,int lost,int mismatch) {
        public boolean balanced() { return mismatch==0 && issued==water+waiting+bank+sprouted+lost; }
    }
    public record Colony(Optional<BlockPos> host,float stores,int strength,long nextSwarmTick) {}
    public record Bees(int radius,int flying,int inside,int managedNests,int otherNests,int otherInside) {
        public int total() { return flying+inside; }
    }
    public record Flow(Vec3 vector,double meanSpeed,int network,boolean unknown,long measuredAt) {}
    public record Sediment(ResourceLocation material,int distance,long nextTick) {}
    public record Deadwood(float decay,boolean fungus,boolean stump) {}
    public record Litter(float mass,float decay,boolean visible,boolean natural) {}
    public record CoveredPlant(ResourceLocation lower,Optional<ResourceLocation> upper,boolean managed) {}
    /** All collections use absolute positions. Plants are indexed by root, even for overhanging trees. */
    public record Chunk(int x,int z,long gameTick,boolean protectedArea,boolean surveyed,
                        Map<BlockPos,Plant> plants,Map<BlockPos,Seeds> seeds,Map<BlockPos,Colony> colonies,
                        Map<BlockPos,Deadwood> deadwood,Map<BlockPos,Litter> litter,Map<BlockPos,Sediment> sediment,
                        Map<BlockPos,CoveredPlant> covered,Set<BlockPos> frozen) {
        public Chunk {
            plants=Map.copyOf(plants); seeds=Map.copyOf(seeds); colonies=Map.copyOf(colonies);
            deadwood=Map.copyOf(deadwood); litter=Map.copyOf(litter); sediment=Map.copyOf(sediment);
            covered=Map.copyOf(covered); frozen=Set.copyOf(frozen);
        }
    }

    /** Built-in and registered command readings. See /terravita read. */
    public static Map<ResourceLocation,Metric> metrics(ServerLevel level) { return EcosystemBridge.metrics(level); }
    /** Empty indicates unavailable data. A zero reading is a valid measurement. */
    public static OptionalInt measure(ServerLevel level,BlockPos at,ResourceLocation metric) {
        return EcosystemBridge.measure(level,at,metric);
    }

    public static Optional<Configuration> configuration(ServerLevel level) { return EcosystemBridge.configuration(level); }
    /** Installed species, including ids disabled for new planting. */
    public static Map<ResourceLocation,SpeciesInfo> species(ServerLevel level) { return EcosystemBridge.species(level); }
    public static Optional<ResourceLocation> speciesFor(ServerLevel level,ItemStack item) {
        return EcosystemBridge.speciesFor(level,item);
    }
    public static Optional<Calendar> calendar(ServerLevel level) { return EcosystemBridge.calendar(level); }
    public static Optional<Status> status(ServerLevel level) { return EcosystemBridge.status(level); }
    public static Optional<Chunk> chunk(ServerLevel level,BlockPos at) { return EcosystemBridge.chunk(level,at); }
    /** Resolves a root, log, stem or attached leaf to its plant. */
    public static Optional<Plant> plantAt(ServerLevel level,BlockPos at) { return EcosystemBridge.plantAt(level,at); }
    public static Optional<Parts> parts(ServerLevel level,BlockPos at) { return EcosystemBridge.parts(level,at); }
    /** Query live, uncovered plants within 0..64 blocks, nearest first. */
    public static List<Plant> nearby(ServerLevel level,BlockPos at,int radius) {
        return EcosystemBridge.nearby(level,at,radius);
    }
    public static Optional<Bees> bees(ServerLevel level,BlockPos at) { return EcosystemBridge.bees(level,at); }
    /** Local food sources used by managed colonies, including flowering plants and wild flowers. */
    public static List<BlockPos> forage(ServerLevel level,BlockPos at) { return EcosystemBridge.forage(level,at); }
    public static Optional<Colony> colonyAt(ServerLevel level,BlockPos nest) { return EcosystemBridge.colonyAt(level,nest); }
    public static Optional<Seeds> seedsAt(ServerLevel level,BlockPos at) { return EcosystemBridge.seedsAt(level,at); }
    /** Journal of marked releases from this block, newest first, including finished batches. */
    public static List<Release> releases(ServerLevel level,BlockPos origin) { return EcosystemBridge.releases(level,origin); }
    /** Uses the same sample budget and short-lived cache as seed movement. */
    public static Optional<Flow> flow(ServerLevel level,BlockPos surface) { return EcosystemBridge.flow(level,surface); }

    /** Single-block protection preflight. Actual multi-block operations check every target again. */
    public static boolean mayEdit(ServerLevel level,BlockPos at,HabitatEditEvent.Kind kind) {
        return EcosystemBridge.mayEdit(level,at,kind);
    }

    /**
     * Check the site, existing plants, protection and resources without editing the world.
     * PlantingEvent is sent only on an actual attempt. Conditions can change between calls.
     */
    public static PlantingResult checkPlanting(ServerLevel level,BlockPos soil,ResourceLocation species) {
        return EcosystemBridge.checkPlanting(level,soil,species);
    }

    /** Mutations return false for vetoes, unknown ids, unavailable positions or invalid state. */
    public static boolean plant(ServerLevel level,BlockPos soil,ResourceLocation species) {
        return EcosystemBridge.plant(level,soil,species);
    }
    /**
     * Request a one-off survey of an existing tree, starting at its lowest log.
     * This also works with automatic surveys disabled. The same ownership,
     * building, placement, event and protection checks apply.
     */
    public static boolean adoptTree(ServerLevel level,BlockPos root) { return EcosystemBridge.adoptTree(level,root); }

    /** Release 1..128 marked seeds on open surface water. */
    public static boolean release(ServerLevel level,BlockPos surface,ResourceLocation species,int count) {
        return EcosystemBridge.release(level,surface,species,count);
    }
    /** Pollinate a flowering plant for the configured duration. */
    public static boolean pollinate(ServerLevel level,BlockPos at) { return EcosystemBridge.pollinate(level,at); }
    /** Apply signed deltas in [-1, 1]. Resulting infection levels saturate at 0 and 1. */
    public static boolean changeHealth(ServerLevel level,BlockPos at,float disease,float beetles) {
        return EcosystemBridge.changeHealth(level,at,disease,beetles);
    }
    /** Add positive food units to a managed nest, up to the configured storage capacity. */
    public static boolean feedColony(ServerLevel level,BlockPos nest,float food) {
        return EcosystemBridge.feedColony(level,nest,food);
    }
}
