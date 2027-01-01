package dev.osc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Per-world settings, warps and kits, saved as osc_essentials.json in the world folder. */
public class Data {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public boolean craftable = false;
    public boolean singleUse = true;
    public boolean rodsOpOnly = true;
    public boolean pvp = true;
    public String npcKit;
    public boolean npcSporadic = true;
    public boolean npcDeathNoise = false;
    /** Accounts whose skins random NPCs borrow. Edit in osc_essentials.json while the world is closed. */
    public List<String> npcPool = new ArrayList<>(List.of(
            "Notch", "jeb_", "Dinnerbone", "Grumm", "slicedlime", "Dream", "GeorgeNotFound", "Sapnap",
            "Grian", "MumboJumbo", "GoodTimesWithScar", "Ph1LzA", "TommyInnit", "Tubbo", "Skeppy",
            "BadBoyHalo", "Purpled", "CaptainSparklez", "DanTDM", "Etho", "Docm77", "ZombieCleo",
            "InTheLittleWood", "LDShadowLady", "Smajor1995", "PearlescentMoon", "GeminiTay", "impulseSV",
            "Wemmbu", "FlameFrags"));
    public Map<String, Warp> warps = new HashMap<>();
    public Map<String, List<KitSlot>> kits = new HashMap<>();

    public record Warp(String dimension, double x, double y, double z, float yaw, float pitch) {}
    public record KitSlot(int slot, JsonElement item) {}

    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("osc_essentials.json");
    }

    public static Data load(MinecraftServer server) {
        try {
            if (Files.exists(file(server))) {
                Data d = GSON.fromJson(Files.readString(file(server)), Data.class);
                if (d != null) {
                    if (d.warps == null) d.warps = new HashMap<>();
                    if (d.kits == null) d.kits = new HashMap<>();
                    d.kits.replaceAll((k, v) -> new ArrayList<>(v));
                    return d;
                }
            }
        } catch (IOException | RuntimeException e) {
            OscMod.LOG.error("Could not read osc_essentials.json, using defaults", e);
        }
        return new Data();
    }

    public void save(MinecraftServer server) {
        try {
            Files.writeString(file(server), GSON.toJson(this));
        } catch (IOException e) {
            OscMod.LOG.error("Could not save osc_essentials.json", e);
        }
    }
}
