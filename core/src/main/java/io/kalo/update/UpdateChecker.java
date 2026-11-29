package io.kalo.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Tells the server when a newer Kalo release exists.
 *
 * <p>It asks GitHub's public releases list on a timer, off the main thread, and compares tags
 * with the running version. The only thing sent is an HTTPS request with a generic User-Agent:
 * nothing about the server, its players or its content. It never downloads or installs
 * anything. Turn it off with {@code update-check.enabled: false}.</p>
 */
public final class UpdateChecker implements Listener {

    static final String RELEASES_URL =
            "https://api.github.com/repos/CyoriaSMP-Team/kalo/releases?per_page=20";
    /** Players with this permission are told about an update when they join. Operators are told regardless. */
    public static final String NOTIFY_PERMISSION = "kalo.update";

    /** A published release that is newer than the running version. */
    public record Release(@NotNull String tag, @NotNull ReleaseVersion version, boolean preRelease,
                          @NotNull String url) {
    }

    private final JavaPlugin plugin;
    private final ReleaseVersion current;
    private final boolean includePreReleases;
    private final boolean notifyPlayers;
    private final Duration interval;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private volatile @Nullable Release latest;
    private volatile @Nullable String lastAnnounced;
    private volatile boolean failureLogged;
    private @Nullable ScheduledTask task;

    private UpdateChecker(JavaPlugin plugin, ReleaseVersion current, boolean includePreReleases,
                          boolean notifyPlayers, Duration interval) {
        this.plugin = plugin;
        this.current = current;
        this.includePreReleases = includePreReleases;
        this.notifyPlayers = notifyPlayers;
        this.interval = interval;
    }

    /**
     * Starts the checker if {@code update-check.enabled} is set and the running version can be
     * parsed.
     *
     * @return the running checker, or {@code null} when it is off
     */
    public static @Nullable UpdateChecker start(@NotNull JavaPlugin plugin) {
        if (!plugin.getConfig().getBoolean("update-check.enabled", true)) {
            return null;
        }
        String running = plugin.getPluginMeta().getVersion();
        ReleaseVersion current = ReleaseVersion.parse(running);
        if (current == null) {
            plugin.getLogger().info("Update check skipped: '" + running + "' is not a release version.");
            return null;
        }
        boolean includePre = switch (plugin.getConfig().getString("update-check.channel", "auto")
                .toLowerCase(Locale.ROOT)) {
            case "all" -> true;
            case "stable" -> false;
            default -> current.isPreRelease(); // auto: pre-release builds follow pre-releases
        };
        long hours = Math.max(1, plugin.getConfig().getLong("update-check.interval-hours", 12));
        UpdateChecker checker = new UpdateChecker(plugin, current, includePre,
                plugin.getConfig().getBoolean("update-check.notify-players", true), Duration.ofHours(hours));
        checker.schedule();
        return checker;
    }

    private void schedule() {
        if (notifyPlayers) {
            plugin.getServer().getPluginManager().registerEvents(this, plugin);
        }
        // First check right at startup so the result is in the startup log. It is one small request
        // on the async scheduler, so it does not compete with pack generation.
        task = plugin.getServer().getAsyncScheduler().runAtFixedRate(plugin, scheduled -> check(),
                1, interval.toSeconds(), TimeUnit.SECONDS);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        client.close();
    }

    /** The newest newer release found so far, if any. */
    public @Nullable Release latest() {
        return latest;
    }

    private void check() {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(RELEASES_URL))
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "Kalo-UpdateCheck")
                    .GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                failed("GitHub answered HTTP " + response.statusCode(), null);
                return;
            }
            failureLogged = false;
            Optional<Release> found = newest(response.body(), current, includePreReleases);
            latest = found.orElse(null);
            found.ifPresent(this::announce);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException | JsonParseException | IllegalArgumentException | IllegalStateException e) {
            failed(e.getClass().getSimpleName() + ": " + e.getMessage(), e);
        }
    }

    private void failed(String reason, @Nullable Exception cause) {
        // Say so once at INFO so a blocked network is discoverable, then stay quiet until it recovers.
        if (!failureLogged) {
            failureLogged = true;
            plugin.getLogger().info("Could not check for a Kalo update (" + reason + "); will retry.");
        }
        if (cause != null) {
            plugin.getLogger().log(Level.FINE, "Update check failed", cause);
        }
    }

    private void announce(Release release) {
        if (release.tag().equals(lastAnnounced)) {
            return;
        }
        lastAnnounced = release.tag();
        plugin.getLogger().info("Kalo " + release.version() + (release.preRelease() ? " (pre-release)" : "")
                + " is available; this server runs " + current + ". " + release.url());
        // Someone with permission may already be online (a reload, or a check that finished late).
        if (notifyPlayers) {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                tell(player, release);
            }
        }
    }

    private void tell(Player player, Release release) {
        // Operators always see it: a permission plugin can leave a node unset or false for them.
        if (!player.isOp() && !player.hasPermission(NOTIFY_PERMISSION)) {
            return;
        }
        player.sendMessage(Component.text("[Kalo] ", NamedTextColor.AQUA)
                .append(Component.text("Version " + release.version() + " is available (this server runs "
                        + current + "). ", NamedTextColor.YELLOW))
                .append(Component.text("[Release notes]", NamedTextColor.GREEN)
                        .clickEvent(ClickEvent.openUrl(release.url()))));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Release release = latest;
        if (release != null) {
            tell(event.getPlayer(), release);
        }
    }

    /**
     * Picks the newest release that is newer than {@code current}. Drafts and tags that are not
     * versions are ignored; pre-releases count only when {@code includePreReleases} is set.
     */
    static Optional<Release> newest(@NotNull String json, @NotNull ReleaseVersion current,
                                    boolean includePreReleases) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonArray()) {
            throw new IllegalArgumentException("releases list is not a JSON array");
        }
        Release best = null;
        JsonArray releases = root.getAsJsonArray();
        for (JsonElement element : releases) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject release = element.getAsJsonObject();
            if (flag(release, "draft") || (flag(release, "prerelease") && !includePreReleases)) {
                continue;
            }
            String tag = text(release, "tag_name");
            ReleaseVersion version = ReleaseVersion.parse(tag);
            String url = text(release, "html_url");
            if (version == null || url == null || version.compareTo(current) <= 0) {
                continue;
            }
            if (best == null || version.compareTo(best.version()) > 0) {
                best = new Release(tag, version, flag(release, "prerelease"), url);
            }
        }
        return Optional.ofNullable(best);
    }

    private static boolean flag(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsBoolean();
    }

    private static @Nullable String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }
}
