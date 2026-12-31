package id.zuya.event;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// Tim, combat log, kebal awal, statistik, dan kamera pemenang
final class Extras implements Listener {
    private record Hit(UUID attacker, long time) {}

    private final ZuyaEvent plugin;
    private final Map<Boolean, Set<UUID>> rosters = new HashMap<>();
    private final Map<Boolean, Map<UUID, Integer>> teams = new HashMap<>();
    private final Map<Boolean, BukkitTask> cameras = new HashMap<>();
    private final Map<UUID, Long> shield = new HashMap<>();
    private final Map<UUID, Hit> hits = new HashMap<>();
    private final File statsFile;
    private final YamlConfiguration stats;

    Extras(ZuyaEvent plugin) {
        this.plugin = plugin;
        statsFile = new File(plugin.getDataFolder(), "stats.yml");
        stats = YamlConfiguration.loadConfiguration(statsFile);
    }

    private boolean flag(String key, boolean def) { return plugin.getConfig().getBoolean(key, def); }
    private int num(String key, int def) { return plugin.getConfig().getInt(key, def); }

    // ---------- Mulai, tim, sebar ----------

    void begin(boolean purge, List<Player> players, Location arena) {
        List<Player> order = new ArrayList<>(players);
        Collections.shuffle(order);
        Set<UUID> roster = new HashSet<>();
        Map<UUID, Integer> team = new HashMap<>();
        int size = Math.max(1, num("team-size", 1));
        // minimal dua tim supaya event bisa punya pemenang
        int count = size == 1 ? order.size() : Math.max(2, (order.size() + size - 1) / size);
        Map<Integer, Location> spots = new HashMap<>();
        boolean spread = flag(purge ? "purge-spread" : "spread", true);
        long until = System.currentTimeMillis() + num("protect-seconds", 30) * 1000L;

        for (int i = 0; i < order.size(); i++) {
            Player p = order.get(i);
            int t = i % count;
            roster.add(p.getUniqueId());
            team.put(p.getUniqueId(), t);
            shield.put(p.getUniqueId(), until);
            p.teleportAsync(spread ? spots.computeIfAbsent(t, k -> randomSpot(arena)) : arena);
        }
        rosters.put(purge, roster);
        teams.put(purge, team);
        if (size > 1) {
            for (Player p : order) {
                p.sendMessage(mm("<aqua>Tim kamu: <white>" + names(purge, p.getUniqueId())));
            }
        }
    }

    private Location randomSpot(Location arena) {
        World w = arena.getWorld();
        if (w.getEnvironment() == World.Environment.NETHER) return arena;
        int radius = (int) Math.max(1, w.getWorldBorder().getSize() / 2 - 10);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int i = 0; i < 30; i++) {
            int x = arena.getBlockX() + r.nextInt(-radius, radius + 1);
            int z = arena.getBlockZ() + r.nextInt(-radius, radius + 1);
            org.bukkit.block.Block ground = w.getHighestBlockAt(x, z);
            if (ground.getType().isSolid()) return ground.getLocation().add(0.5, 1, 0.5);
        }
        return arena;
    }

    private String names(boolean purge, UUID member) {
        Map<UUID, Integer> team = teams.getOrDefault(purge, Map.of());
        Integer t = team.get(member);
        List<String> list = new ArrayList<>();
        for (Map.Entry<UUID, Integer> e : team.entrySet()) {
            if (e.getValue().equals(t)) list.add(Bukkit.getOfflinePlayer(e.getKey()).getName());
        }
        return list.isEmpty() ? String.valueOf(Bukkit.getOfflinePlayer(member).getName()) : String.join(", ", list);
    }

    // true jika semua yang masih hidup satu tim
    boolean lastTeam(boolean purge, Set<UUID> alive) {
        if (alive.size() <= 1) return true;
        Map<UUID, Integer> team = teams.getOrDefault(purge, Map.of());
        return alive.stream().map(id -> team.getOrDefault(id, -1 - id.hashCode())).distinct().count() <= 1;
    }

    // ---------- Proteksi, friendly fire, combat log ----------

    private boolean shielded(Player p) {
        return plugin.fighting(p) && shield.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAnyDamage(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.VOID
                && e.getEntity() instanceof Player p && shielded(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)
                || !(e.getDamageSource().getCausingEntity() instanceof Player attacker)
                || attacker.equals(victim) || !plugin.fighting(victim)) return;
        boolean purge = plugin.inPurge(victim);
        Map<UUID, Integer> team = teams.getOrDefault(purge, Map.of());
        Integer a = team.get(attacker.getUniqueId());
        if (shielded(attacker) || (!flag("friendly-fire", false) && a != null && a.equals(team.get(victim.getUniqueId())))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTag(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof Player victim
                && e.getDamageSource().getCausingEntity() instanceof Player attacker
                && !attacker.equals(victim) && plugin.fighting(victim)) {
            hits.put(victim.getUniqueId(), new Hit(attacker.getUniqueId(), System.currentTimeMillis()));
        }
    }

    void combatLog(Player p) {
        Hit hit = hits.remove(p.getUniqueId());
        if (!flag("combat-log", true) || hit == null || !plugin.fighting(p)
                || System.currentTimeMillis() - hit.time() > 20_000) return;
        for (ItemStack item : p.getInventory().getContents()) {
            if (item != null) p.getWorld().dropItemNaturally(p.getLocation(), item);
        }
        p.getInventory().clear();
        plugin.creditKill(hit.attacker(), plugin.inPurge(p));
        add(hit.attacker(), "kills");
        for (Player other : p.getWorld().getPlayers()) {
            other.sendMessage(mm("<red>" + p.getName() + " kabur saat bertarung dan dihitung mati."));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        PlayerQuitEvent.QuitReason why = e.getReason();
        if (why == PlayerQuitEvent.QuitReason.DISCONNECTED || why == PlayerQuitEvent.QuitReason.TIMED_OUT) {
            combatLog(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = victim.getKiller();
        hits.remove(victim.getUniqueId());
        if (killer != null && killer != victim && plugin.fighting(victim) && plugin.fighting(killer)) {
            add(killer.getUniqueId(), "kills");
        }
    }

    // ---------- Statistik ----------

    private void add(UUID id, String key) {
        stats.set(id + ".name", Bukkit.getOfflinePlayer(id).getName());
        stats.set(id + "." + key, stats.getInt(id + "." + key) + 1);
        try { stats.save(statsFile); }
        catch (IOException ex) { plugin.getLogger().warning("Gagal menyimpan stats.yml: " + ex.getMessage()); }
    }

    void top(Player p) {
        List<String> ids = new ArrayList<>(stats.getKeys(false));
        ids.sort(Comparator.comparingInt((String id) -> stats.getInt(id + ".wins"))
            .thenComparingInt(id -> stats.getInt(id + ".kills")).reversed());
        p.sendMessage(mm("<gold><bold>TOP EVENT"));
        if (ids.isEmpty()) p.sendMessage(mm("<gray>Belum ada data."));
        for (int i = 0; i < Math.min(10, ids.size()); i++) {
            String id = ids.get(i);
            p.sendMessage(mm("<yellow>" + (i + 1) + ". <white>" + stats.getString(id + ".name", "?")
                + " <gray>menang " + stats.getInt(id + ".wins") + ", kill " + stats.getInt(id + ".kills")));
        }
    }

    // ---------- Pemenang dan kamera sinematik ----------

    long endDelay() { return flag("cinematic", true) ? 170L : 100L; }

    void win(boolean purge, World w, UUID id) {
        if (id == null) return;
        Map<UUID, Integer> team = teams.getOrDefault(purge, Map.of());
        Integer t = team.get(id);
        Set<UUID> winners = new HashSet<>(Set.of(id));
        team.forEach((member, n) -> { if (n.equals(t)) winners.add(member); });
        winners.forEach(member -> add(member, "wins"));
        String label = names(purge, id);
        if (winners.size() > 1) {
            for (Player p : w.getPlayers()) p.sendMessage(mm("<gold>Tim pemenang: <white>" + label));
        }

        Player star = Bukkit.getPlayer(id);
        if (!flag("cinematic", true) || star == null || star.isDead() || !star.getWorld().equals(w)) return;
        List<Player> viewers = new ArrayList<>();
        for (UUID member : rosters.getOrDefault(purge, Set.of())) {
            Player p = Bukkit.getPlayer(member);
            if (p != null && !winners.contains(member) && !p.isDead() && p.getWorld().equals(w)) viewers.add(p);
        }
        for (UUID member : winners) {
            Player p = Bukkit.getPlayer(member);
            if (p != null) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 160, 0));
                shield.put(member, System.currentTimeMillis() + 15_000);
            }
        }
        for (Player p : viewers) {
            p.setGameMode(GameMode.SPECTATOR);
            p.showTitle(Title.title(mm("<gradient:#ffd700:#ff8c00><bold>" + star.getName()), mm("<yellow>PEMENANG"),
                Title.Times.times(Duration.ofMillis(800), Duration.ofSeconds(5), Duration.ofSeconds(1))));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        }

        Location center = star.getLocation();
        int[] tick = {0};
        stopCamera(purge);
        cameras.put(purge, Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (tick[0]++ >= 150) {
                stopCamera(purge);
                return;
            }
            // satu putaran sambil mendekat pelan
            double angle = tick[0] * Math.PI * 2 / 150;
            double distance = 7 - 3.0 * tick[0] / 150;
            Location focus = (star.isOnline() && star.getWorld().equals(w) ? star.getLocation() : center).clone().add(0, 1.4, 0);
            Location eye = focus.clone().add(Math.cos(angle) * distance, 2, Math.sin(angle) * distance);
            eye.setDirection(focus.toVector().subtract(eye.toVector()));
            for (Player p : viewers) {
                if (p.isOnline() && p.getGameMode() == GameMode.SPECTATOR && p.getWorld().equals(w)) p.teleport(eye);
            }
        }, 1L, 1L));
    }

    private void stopCamera(boolean purge) {
        BukkitTask task = cameras.remove(purge);
        if (task != null) task.cancel();
    }

    void end(boolean purge) {
        stopCamera(purge);
        rosters.getOrDefault(purge, Set.of()).forEach(id -> {
            shield.remove(id);
            hits.remove(id);
        });
        rosters.remove(purge);
        teams.remove(purge);
    }

    // ---------- Menu ----------

    void menu(Player p) {
        if (!p.hasPermission("zuyaevent.admin")) return;
        int size = num("team-size", 1);
        int protect = num("protect-seconds", 30);
        show(p, "<light_purple><bold>FITUR EKSTRA", List.of(
            button("Tim: <aqua>" + (size == 1 ? "Solo" : size == 2 ? "Duo" : "Trio"), () -> cycle(p, "team-size", size % 3 + 1)),
            toggle(p, "friendly-fire", "Friendly fire", false),
            toggle(p, "combat-log", "Combat log", true),
            button("Kebal awal: <aqua>" + protect + " dtk", () -> cycle(p, "protect-seconds", protect >= 60 ? 0 : protect + 15)),
            button("Purge: <aqua>" + (flag("purge-spread", true) ? "Sebar" : "Satu titik"),
                () -> cycle(p, "purge-spread", !flag("purge-spread", true))),
            toggle(p, "cinematic", "Kamera pemenang", true),
            button("<gray>← Kembali", () -> plugin.adminMenu(p))
        ));
    }

    private ActionButton toggle(Player p, String key, String name, boolean def) {
        boolean value = flag(key, def);
        return button(name + (value ? ": <green>ON" : ": <red>OFF"), () -> cycle(p, key, !value));
    }

    private void cycle(Player p, String key, Object value) {
        if (!p.hasPermission("zuyaevent.admin")) return;
        plugin.getConfig().set(key, value);
        plugin.saveConfig();
        menu(p);
    }

    private static void show(Player p, String title, List<ActionButton> buttons) {
        p.showDialog(Dialog.create(f -> f.empty()
            .base(DialogBase.builder(mm(title)).build())
            .type(DialogType.multiAction(buttons).columns(2)
                .exitAction(ActionButton.builder(mm("Tutup")).build()).build())));
    }

    private static ActionButton button(String label, Runnable run) {
        ClickCallback.Options opts = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build();
        return ActionButton.builder(mm(label)).width(180)
            .action(DialogAction.customClick((v, a) -> run.run(), opts)).build();
    }

    private static Component mm(String s) { return MiniMessage.miniMessage().deserialize(s); }
}
