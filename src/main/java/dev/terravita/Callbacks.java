package dev.terravita;

import dev.terravita.api.EcologyEvent;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;
import net.neoforged.neoforge.common.NeoForge;

/** Synchronous listeners may inspect the world but must never mutate the
 * collections being iterated by a simulation step or protection preflight. */
final class Callbacks {
    private static int depth;
    static boolean dispatching() { return depth!=0; }

    static <T> T call(java.util.function.Supplier<T> callback) {
        depth++;
        try { return callback.get(); }
        finally { depth--; }
    }

    static <E extends Event> E post(E event) {
        depth++;
        try { return NeoForge.EVENT_BUS.post(event); }
        finally { depth--; }
    }
    static void emit(ServerLevel level,BlockPos pos,EcologyEvent.Kind kind,Species species,double amount) {
        post(new EcologyEvent(level,pos,kind,Optional.ofNullable(species).map(s->s.key),amount));
    }
}
