package dev.terravita.api;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;

/**
 * Posted on NeoForge.EVENT_BUS on the server thread for each candidate ruleset,
 * including validation-only runs. Supply declarative format-1 JSON, without
 * changing the world. Profiles are applied before operator and datapack files.
 */
public final class RegisterProfilesEvent extends Event {
    private final Map<ResourceLocation,String> profiles=new TreeMap<>();
    public void register(ResourceLocation id,String json) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(json);
        if (profiles.putIfAbsent(id,json)!=null) throw new IllegalArgumentException("Duplicate profile "+id);
    }
    public Map<ResourceLocation,String> profiles() { return Collections.unmodifiableMap(profiles); }
}
