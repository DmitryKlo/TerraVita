package dev.terravita;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import static com.mojang.brigadier.arguments.StringArgumentType.*;
import static dev.terravita.CommandsTV.inWorld;
import static net.minecraft.commands.Commands.*;

final class RuleCommands {
    static LiteralArgumentBuilder<CommandSourceStack> build() {
        var config=literal("config").requires(src->src.hasPermission(2))
                .executes(inWorld(c->success(c.getSource(),Rules.status())));
        for (String op:List.of("reload","check","export")) config.then(literal(op).executes(inWorld(c->{
            var server=c.getSource().getServer();
            var result=op.equals("export")?Rules.export(server):Rules.reload(server,op.equals("reload"));
            return result.ok()?success(c.getSource(),result.message()):fail(c.getSource(),result.message());
        })));
        for (String op:List.of("get","set","unset")) {
            var key=argument("key",word()).suggests((c,b)->SharedSuggestionProvider.suggest(
                    Arrays.stream(Rule.values()).map(r->r.key),b));
            if (op.equals("set")) key.then(argument("value",word()).suggests((c,b)->{
                var rule=find(c);
                if (rule==null) return b.buildFuture();
                return SharedSuggestionProvider.suggest(rule.toggle?List.of("true","false"):
                        List.of(rule.initial.toString()),b);
            }).executes(inWorld(c->run(c,op))));
            else key.executes(inWorld(c->run(c,op)));
            config.then(literal(op).then(key));
        }
        return config;
    }

    private static Rule find(CommandContext<CommandSourceStack> ctx) {
        var key=getString(ctx,"key");
        for (var r:Rule.values()) if (r.key.equalsIgnoreCase(key)) return r;
        return null;
    }
    private static int run(CommandContext<CommandSourceStack> ctx,String op) {
        var src=ctx.getSource();
        var rule=find(ctx);
        if (rule==null) return fail(src,"Unknown setting "+getString(ctx,"key"));
        if (!op.equals("get")) {
            String value=op.equals("set")?getString(ctx,"value"):null;
            var result=Rules.edit(src.getServer(),new RuleOverrides.Change(rule,value));
            if (!result.ok()) return fail(src,result.message());
        }
        String value=rule.toggle?Boolean.toString(rule.on()):Rules.current().settings().get(rule).toString();
        String range=rule.toggle?"true/false":(rule.integral()?"integer ":"decimal ")+rule.min+".."+rule.max;
        return success(src,rule.key+"="+value+" ("+range+") revision="+Rules.current().revision());
    }
    private static int success(CommandSourceStack source,String message) {
        source.sendSuccess(()->Component.literal(message),false);
        return 1;
    }
    private static int fail(CommandSourceStack source,String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }
}
