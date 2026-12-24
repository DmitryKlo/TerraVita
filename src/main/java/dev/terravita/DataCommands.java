package dev.terravita;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import dev.terravita.api.SoilApi;
import dev.terravita.api.TerraVitaApi;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import static com.mojang.brigadier.arguments.FloatArgumentType.*;
import static dev.terravita.CommandsTV.inWorld;
import static net.minecraft.commands.Commands.*;

/** Operator-only primitives for datapack functions. Report an execution failure
 * for missing data so execute store success can distinguish it from zero. */
final class DataCommands {
    private static final SimpleCommandExceptionType EMPTY=new SimpleCommandExceptionType(
            Component.literal("TerraVita reading unavailable"));
    private static final SimpleCommandExceptionType DENIED=new SimpleCommandExceptionType(
            Component.literal("TerraVita edit rejected"));

    static void add(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(operator("read").then(argument("metric",ResourceLocationArgument.id())
                .suggests((c,b)->SharedSuggestionProvider.suggestResource(
                        TerraVitaApi.metrics(c.getSource().getLevel()).keySet(),b))
                .then(argument("pos",BlockPosArgument.blockPos()).executes(inWorld(DataCommands::read)))));
        var organic=argument("organic",floatArg(-1,1)).executes(inWorld(c->amend(c,false)));
        organic.then(argument("ph",floatArg(-14,14)).then(argument("succession",floatArg(-1,1))
                .then(argument("depth",floatArg(-64,64)).executes(inWorld(c->amend(c,true))))));
        root.then(operator("amend").then(argument("pos",BlockPosArgument.blockPos())
                .then(argument("water",floatArg(-1,1)).then(argument("nutrients",floatArg(-1,1)).then(organic)))));
        root.then(operator("pollinate").then(argument("pos",BlockPosArgument.blockPos())
                .executes(inWorld(c->edit(c,TerraVitaApi.pollinate(c.getSource().getLevel(),BlockPosArgument.getBlockPos(c,"pos")))))));
        root.then(operator("feed").then(argument("pos",BlockPosArgument.blockPos())
                .then(argument("food",floatArg(Float.MIN_VALUE)).executes(inWorld(c->edit(c,TerraVitaApi.feedColony(
                        c.getSource().getLevel(),BlockPosArgument.getBlockPos(c,"pos"),getFloat(c,"food"))))))));
        root.then(operator("health").then(argument("pos",BlockPosArgument.blockPos())
                .then(argument("disease",floatArg(-1,1)).then(argument("beetles",floatArg(-1,1))
                .executes(inWorld(c->edit(c,TerraVitaApi.changeHealth(c.getSource().getLevel(),BlockPosArgument.getBlockPos(c,"pos"),
                        getFloat(c,"disease"),getFloat(c,"beetles")))))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> operator(String name) {
        return literal(name).requires(s->s.hasPermission(2));
    }
    private static int read(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var level=c.getSource().getLevel();
        var key=ResourceLocationArgument.getId(c,"metric");
        if (key.getNamespace().equals("minecraft")) key=ResourceLocation.fromNamespaceAndPath("terravita",key.getPath());
        var at=BlockPosArgument.getBlockPos(c,"pos");
        var sample=TerraVitaApi.measure(level,at,key);
        if (sample.isEmpty()) throw EMPTY.create();
        int result=sample.getAsInt();
        var spec=TerraVitaApi.metrics(level).get(key);
        String message=key+"="+result+" (scale="+spec.scale()+" "+spec.unit()+")";
        c.getSource().sendSuccess(()->Component.literal(message),false);
        return result;
    }

    private static int amend(CommandContext<CommandSourceStack> c,boolean extended) throws CommandSyntaxException {
        var level=c.getSource().getLevel();
        var at=BlockPosArgument.getBlockPos(c,"pos");
        if (TerraVita.paused) throw DENIED.create();
        var result=SoilApi.amendHabitat(level,at,getFloat(c,"water"),getFloat(c,"nutrients"),
                getFloat(c,"organic"),extended?getFloat(c,"ph"):0,extended?getFloat(c,"succession"):0,
                extended?getFloat(c,"depth"):0);
        return edit(c,result.isPresent());
    }
    private static int edit(CommandContext<CommandSourceStack> c,boolean ok) throws CommandSyntaxException {
        if (!ok) throw DENIED.create();
        c.getSource().sendSuccess(()->Component.literal("TerraVita edit applied"),false);
        return 1;
    }
}
