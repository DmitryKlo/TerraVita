package dev.terravita;

/** One schema for file validation, operator inspection and the integration API. */
enum Rule {
    NATURAL("trees.adoptNatural",true),
    PIONEERS("plants.pioneers",true),
    REPRODUCE("plants.reproduction",true),
    MAX_PLANTS("plants.perChunk",26,1,256),
    MIN_SPACE("plants.treeSpacing",5,1,16),
    GROWTH("trees.growthRate",1.,0,16),
    ROOT_TIME("trees.rootingTicks",60,1,24000),
    STEP_TIME("trees.stepTicks",40,1,24000),
    SEEDLING_STRESS("trees.seedlingStressDays",5,1,365),
    TREE_STRESS("trees.stressDays",12,1,365),
    HERB_STRESS("plants.herbStressDays",2,1,365),
    LOG_BONUS("trees.maxBonusLogs",3,0,16),
    FALL_LENGTH("trees.maxFallenLogs",12,0,32),
    BEETLE_RISK("health.beetleRisk",1.,0,10),
    BEETLE_RADIUS("health.beetleRadius",12,1,48),
    DISEASE("health.diseaseRate",1.,0,10),
    FIRE("fire.ignition",true),
    FIRE_TICKS("fire.durationTicks",160,20,24000),
    FIRE_SPREAD("fire.spreadRate",1.,0,10),
    GRAZE("animals.grazing",true),
    ANIMAL_DELAY("animals.grazingCooldownTicks",800,20,24000),
    ANIMAL_REST("animals.restTicks",1400,20,24000),
    ANIMAL_FOOD("animals.nutrients",.026,0,1),
    ANIMAL_HUMUS("animals.organicMatter",.065,0,1),
    SEED_CAP("seeds.lotsPerChunk",48,1,256),
    SEED_DAYS("seeds.lifetimeDays",12,1,365),
    SEED_ATTEMPTS("seeds.landAttempts",4,0,32),
    STREAM_TREE("seeds.treeRiverBatch",10,0,128),
    STREAM_HERB("seeds.herbRiverBatch",3,0,128),
    WATER_SAMPLES("rivers.flowSamplesPerTick",12,1,128),
    EROSION("rivers.erosion",true),
    EROSION_PACE("rivers.erosionSpeed",.48,0,32),
    EROSION_DELAY("rivers.bankCooldownDays",3,1,365),
    BAR_PACE("rivers.depositionSpeed",.42,0,32),
    BAR_DISTANCE("rivers.depositionDistance",64,1,1024),
    DECOMPOSE("soil.decompositionRate",.012,0,1),
    MINERALIZE("soil.nutrientReturn",.55,0,1),
    RAIN("soil.rainMoisture",.24,0,1),
    PH_RATE("soil.phRecovery",.035,0,1),
    SUCCESSION("soil.successionRate",1.,0,16),
    TEMP_OFFSET("climate.temperatureOffset",0.,-50,50),
    LAPSE("climate.altitudeCooling",.095,0,1),
    LITTER_FOOD("litter.nutrients",.0045,0,.05),
    LITTER_MASS("litter.organicMatter",.014,0,.05),
    THAW("litter.canopyMeltFraction",.0625,0,1),
    ROT("wood.decayRate",1.,0,16),
    FUNGI("wood.fungalBoost",2.6,1,16),
    NESTS("bees.newNests",true),
    NEST_CAP("bees.nestsPerArea",2,1,16),
    FORAGE("bees.flowerRadius",9,1,24),
    UPKEEP("bees.upkeep",.56,.01,8),
    BEE_CAP("bees.localLimit",6,2,48),
    SPACING("bees.nestSpacing",32,8,64),
    FLOWERS("bees.flowersPerBee",6,1,64),
    NECTAR("bees.nectarPerFlower",.34,0,4),
    STORAGE("bees.storage",132.,12,4096),
    BROOD("bees.broodReserve",34.,10,4096),
    FALL("bees.autumnEffort",.32,0,1),
    WINTER("bees.winterEffort",.06,0,1),
    RAIN_FLIGHT("bees.rainEffort",.40,0,1),
    SWARM("bees.swarmReserve",48.,24,4096),
    SWARM_DAYS("bees.swarmCooldownDays",12,1,365),
    POLLEN_DAYS("bees.pollinationDays",2,1,30),
    VISITS("budget.chunkVisits",12,1,48),
    FAST_VISITS("budget.fastChunkVisits",32,1,96),
    FOLIAGE("budget.foliageEdits",48,1,4096),
    FAST_FOLIAGE("budget.fastFoliageEdits",384,1,4096),
    SNOW("budget.snowEdits",384,1,4096),
    WEATHER("budget.weatherSamples",1024,1,4096),
    WEATHER_EDITS("budget.weatherEdits",160,1,4096);

    final String key;
    final Number initial;
    final double min,max;
    final boolean toggle;

    Rule(String key,boolean value) { this(key,value?1:0,0,1,true); }
    Rule(String key,Number value,double min,double max) { this(key,value,min,max,false); }
    Rule(String key,Number value,double min,double max,boolean toggle) {
        this.key=key; this.initial=value; this.min=min; this.max=max; this.toggle=toggle;
    }
    boolean integral() { return initial instanceof Integer; }
    int i() { return Rules.current().settings().get(this).intValue(); }
    float f() { return Rules.current().settings().get(this).floatValue(); }
    double d() { return Rules.current().settings().get(this).doubleValue(); }
    boolean on() { return i()!=0; }
}
