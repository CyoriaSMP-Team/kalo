package net.momirealms.craftengine.bukkit.plugin;

/**
 * The engine probe only. Kalo claims the {@code CraftEngine} name for its API shim, and plugins such as
 * InteractiveChatDiscordSrvAddon then ask for the engine itself. There is none, so the answer is null:
 * without this class the question is a NoClassDefFoundError.
 */
public final class BukkitCraftEngine {

    private BukkitCraftEngine() {
    }

    public static BukkitCraftEngine instance() {
        return null;
    }
}
