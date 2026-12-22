package dev.terravita;

import io.netty.buffer.ByteBuf;
import java.lang.ref.WeakReference;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** The accelerated calendar follows server ticks even if FPS and server TPS differ. */
public record SeasonSync(int ticks, boolean controlled) implements CustomPacketPayload {
    private static final Type<SeasonSync> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("terravita","season"));
    private static final StreamCodec<ByteBuf,SeasonSync> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SeasonSync::ticks, ByteBufCodecs.BOOL, SeasonSync::controlled, SeasonSync::new);

    @Override public Type<SeasonSync> type() { return TYPE; }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(TYPE,CODEC,(packet,context)->{
            if (ModList.get().isLoaded("sereneseasons")) Client.accept(context.player().level(),packet);
        });
    }

    static void send(ServerLevel level,int ticks,boolean controlled) {
        if (!level.players().isEmpty())
            PacketDistributor.sendToPlayersInDimension(level,new SeasonSync(ticks,controlled));
    }

    /** Main client thread only. A new world or reconnect always starts on the native clock. */
    public static final class Client {
        private static WeakReference<Level> bound = new WeakReference<>(null);

        private static void accept(Level level,SeasonSync packet) {
            if (level.dimension()!=Level.OVERWORLD || packet.ticks<0) return;
            if (!packet.controlled) bound.clear();
            else if (bound.get()!=level) bound=new WeakReference<>(level);
            sereneseasons.season.SeasonHandlerClient.clientSeasonCycleTicks.put(Level.OVERWORLD,packet.ticks);
        }

        public static boolean driving(Object dimension) {
            Level level=bound.get();
            return level!=null && dimension==Level.OVERWORLD && level==net.minecraft.client.Minecraft.getInstance().level;
        }
    }
}
