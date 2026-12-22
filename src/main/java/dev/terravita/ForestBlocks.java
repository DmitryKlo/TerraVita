package dev.terravita;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.*;

/** Plantable ecological saplings have their own items. Ordinary saplings keep their vanilla behaviour. */
final class ForestBlocks {
    static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("terravita");
    static final DeferredRegister.Items ITEMS=DeferredRegister.createItems("terravita");
    static final DeferredRegister<CreativeModeTab> TABS=DeferredRegister.create(Registries.CREATIVE_MODE_TAB,"terravita");
    static final DeferredBlock<FallenLeaves> LITTER=BLOCKS.register("leaf_litter",FallenLeaves::new);
    static final Map<Species,DeferredBlock<Seedling>> SAPLINGS=new EnumMap<>(Species.class);

    static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(LITTER);
        for (Species s:Species.values()) if (s.tree() && s.installed()) {
            var block=BLOCKS.register(s.id()+"_sapling",()->new Seedling(s));
            SAPLINGS.put(s,block);
            ITEMS.registerSimpleBlockItem(block);
        }
        TABS.register("forest",()->CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.terravita.forest"))
                .icon(()->new ItemStack(SAPLINGS.get(Species.OAK).get()))
                .displayItems((features,out)->contents().forEach(out::accept))
                .build());
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TABS.register(bus);
    }

    static Set<Item> contents() {
        Set<Item> entries=new LinkedHashSet<>();
        for (var item:ITEMS.getEntries()) entries.add(item.get());
        for (Species s:Species.values()) if (s.available()) {
            if (s.tree()) entries.add(s.stem().asItem());
            entries.add(s.foliage().asItem());
        }
        Collections.addAll(entries,Items.MANGROVE_ROOTS,Items.FLOWERING_AZALEA_LEAVES,Items.RED_MUSHROOM,
                Items.BROWN_MUSHROOM,Items.BEE_NEST,Items.BEEHIVE,Items.STICK);
        entries.remove(Items.AIR);
        return entries;
    }

    static Species species(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof Seedling sapling?sapling.species:null;
    }

    private abstract static class GroundCover extends Block {
        GroundCover(BlockBehaviour.Properties properties) { super(properties); }

        @Override protected boolean canSurvive(BlockState state,LevelReader level,BlockPos at) {
            var soil=level.getBlockState(at.below());
            return !soil.is(Blocks.FARMLAND) && Soils.ground(soil)!=null;
        }
        @Override protected BlockState updateShape(BlockState state,Direction side,BlockState other,
                LevelAccessor level,BlockPos pos,BlockPos neighbour) {
            return side==Direction.DOWN && !state.canSurvive(level,pos)?Blocks.AIR.defaultBlockState():state;
        }
        @Override protected void onPlace(BlockState state,Level level,BlockPos pos,BlockState prior,boolean moved) {
            if (!level.isClientSide && !prior.is(this)) level.scheduleTick(pos,this,1);
        }
    }

    static final class Seedling extends GroundCover {
        final Species species;
        private static final VoxelShape SHAPE=Block.box(2,0,2,14,14,14);
        Seedling(Species s) {
            super(BlockBehaviour.Properties.of().mapColor(MapColor.PLANT).noCollission().noOcclusion()
                    .instabreak().sound(SoundType.GRASS).pushReaction(PushReaction.DESTROY));
            species=s;
        }
        @Override protected VoxelShape getShape(BlockState state,BlockGetter world,BlockPos pos,CollisionContext ctx) {
            return SHAPE;
        }
        @Override protected void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random) {
            if (TerraVita.active && level.dimension()==Level.OVERWORLD) TreeGrowth.register(level,pos,species);
        }
    }

    static final class FallenLeaves extends GroundCover {
        static final IntegerProperty AGE=BlockStateProperties.AGE_2;
        private static final VoxelShape SHAPE=Block.box(0,0,0,16,1.5,16);
        FallenLeaves() {
            super(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).noCollission().noOcclusion()
                    .instabreak().sound(SoundType.AZALEA_LEAVES).replaceable().pushReaction(PushReaction.DESTROY));
            registerDefaultState(defaultBlockState().setValue(AGE,0));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
            builder.add(AGE);
        }
        @Override protected VoxelShape getShape(BlockState state,BlockGetter world,BlockPos pos,CollisionContext ctx) {
            return SHAPE;
        }
        @Override protected void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random) {
            if (TerraVita.active && level.dimension()==Level.OVERWORLD) ForestFloor.register(level,pos,state.getValue(AGE));
        }
    }
}
