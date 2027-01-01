package id.zuya.event;

import org.bukkit.util.Vector;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.scoreboard.*;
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
    private final Lens lens = new Lens();
    private final Map<UUID, Long> shield = new HashMap<>();
    private final Map<UUID, Hit> hits = new HashMap<>();
    private final Map<Boolean, BukkitTask> intros = new HashMap<>();
    private final Map<Boolean, List<Entity>> introFigures = new HashMap<>();
    private final Map<Boolean, List<Scene>> introScenes = new HashMap<>();
    private final Map<Boolean, Map<UUID, Location>> introBack = new HashMap<>();
    private final Map<Boolean, List<Entity>> figures = new HashMap<>();
    // Tim The Purge: ketua -> anggota (termasuk ketua)
    private final Map<UUID, Set<UUID>> purgeTeams = new LinkedHashMap<>();
    private final Set<UUID> approved = new HashSet<>();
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
        int size = Math.max(1, Math.min(5, num("team-size", 1)));
        if (purge) {
            int next = 0;
            Set<UUID> online = new HashSet<>();
            order.forEach(p -> online.add(p.getUniqueId()));
            for (UUID leader : approved) {
                for (UUID member : purgeTeams.getOrDefault(leader, Set.of())) {
                    if (online.contains(member)) team.put(member, next);
                }
                next++;
            }
            for (Player p : order) {
                if (!team.containsKey(p.getUniqueId())) team.put(p.getUniqueId(), next++);
            }
            if (order.size() > 1 && new HashSet<>(team.values()).size() < 2) {
                for (Player p : order) team.put(p.getUniqueId(), next++);
                Bukkit.broadcast(mm("<red>Hanya ada satu tim, semua main solo."));
            }
        } else {
            // minimal dua tim supaya event bisa punya pemenang
            int count = size == 1 ? order.size() : Math.max(2, (order.size() + size - 1) / size);
            for (int i = 0; i < order.size(); i++) team.put(order.get(i).getUniqueId(), i % count);
        }
        Map<Integer, Location> spots = new HashMap<>();
        boolean spread = flag(purge ? "purge-spread" : "spread", true);
        long until = System.currentTimeMillis() + num("protect-seconds", 30) * 1000L;

        for (Player p : order) {
            int t = team.get(p.getUniqueId());
            roster.add(p.getUniqueId());
            shield.put(p.getUniqueId(), until);
            p.teleportAsync(spread ? spots.computeIfAbsent(t, k -> randomSpot(arena)) : arena);
        }
        rosters.put(purge, roster);
        teams.put(purge, team);
        if (hasTeams(purge)) {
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
        if (plugin.dying(p)) return;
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

    // ---------- Warna tim: hijau teman, merah musuh ----------

    private boolean hasTeams(boolean purge) {
        Map<UUID, Integer> team = teams.getOrDefault(purge, Map.of());
        return new HashSet<>(team.values()).size() < team.size();
    }

    void board(boolean purge, Player viewer, Scoreboard shared) {
        Objective source = shared.getObjective(DisplaySlot.SIDEBAR);
        if (!hasTeams(purge) || source == null) {
            viewer.setScoreboard(shared);
            return;
        }
        Scoreboard own = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective copy = own.registerNewObjective(source.getName(), Criteria.DUMMY, source.displayName());
        copy.setDisplaySlot(DisplaySlot.SIDEBAR);
        copy.numberFormat(NumberFormat.blank());
        for (String entry : shared.getEntries()) {
            Score from = source.getScore(entry);
            if (!from.isScoreSet()) continue;
            Score to = copy.getScore(entry);
            to.setScore(from.getScore());
            to.customName(from.customName());
        }
        Team ally = own.registerNewTeam("ally");
        Team foe = own.registerNewTeam("foe");
        ally.color(NamedTextColor.GREEN);
        foe.color(NamedTextColor.RED);
        Map<UUID, Integer> team = teams.getOrDefault(purge, Map.of());
        Integer mine = team.get(viewer.getUniqueId());
        team.forEach((id, n) -> {
            String name = Bukkit.getOfflinePlayer(id).getName();
            if (name != null) (n.equals(mine) ? ally : foe).addEntry(name);
        });
        viewer.setScoreboard(own);
    }

    // ---------- Kamera hitung mundur ----------

    void intro(boolean purge, Location center, List<Player> players) {
        endIntro(purge);
        if (!flag("cinematic", true)) return;
        Map<UUID, Location> back = new HashMap<>();
        for (Player p : players) {
            if (p.isDead() || !p.getWorld().equals(center.getWorld())) continue;
            back.put(p.getUniqueId(), p.getLocation());
            p.setGameMode(GameMode.SPECTATOR);
        }
        introBack.put(purge, back);

        // Mannequin tiap peserta berdiri di posisinya masing-masing
        List<Entity> spawned = new ArrayList<>();
        World w = center.getWorld();
        back.forEach((id, at) -> {
            Player member = Bukkit.getPlayer(id);
            if (member == null) return;
            at.getChunk().addPluginChunkTicket(plugin);
            for (boolean bedrock : new boolean[] {false, true}) {
                Entity figure = figure(at, member, true, bedrock);
                spawned.add(figure);
                for (Player viewer : w.getPlayers()) {
                    if ((viewer.getUniqueId().getMostSignificantBits() == 0) == bedrock) viewer.showEntity(plugin, figure);
                }
            }
        });
        introFigures.put(purge, spawned);

        // Panggung tiap peserta (dibatasi 12 agar tidak berat)
        List<Scene> stages = new ArrayList<>();
        back.values().stream().limit(12).forEach(at -> {
            Scene scene = new Scene(plugin, at);
            scene.build(purge ? Scene.Theme.NERAKA : Scene.Theme.PETIR);
            stages.add(scene);
        });
        introScenes.put(purge, stages);

        List<UUID> order = new ArrayList<>(back.keySet());
        int[] tick = {0};
        intros.put(purge, Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            int now = tick[0]++;
            double angle = now * Math.PI * 2 / 160;
            if (now % 2 == 0) {
                for (Location at : back.values()) {
                    w.spawnParticle(Particle.END_ROD, at.clone().add(Math.cos(now * 0.3) * 1.5, (now % 40) * 0.08,
                        Math.sin(now * 0.3) * 1.5), 3, 0.05, 0.05, 0.05, 0);
                    w.spawnParticle(purge ? Particle.FLAME : Particle.ELECTRIC_SPARK, at, 6, 2, 0.2, 2, 0.02);
                }
            }
            if (now % 40 == 20) {
                for (Location at : back.values()) w.strikeLightningEffect(at.clone().add(3, 0, 3));
                stages.forEach(stage -> stage.slash(2.4f));
            }
            if (now % 20 == 0) {
                for (UUID id : order) {
                    Player p = watcher(id);
                    if (p != null) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1f, 0.6f);
                }
            }
            for (int i = 0; i < order.size(); i++) {
                Player p = watcher(order.get(i));
                if (p == null) continue;
                // diri sendiri dulu 5 detik, lalu pemain lain tiap 2 detik
                int shift = now < 100 ? 0 : 1 + (now - 100) / 40;
                Location focus = back.get(order.get((i + shift) % order.size())).clone().add(0, 1.2, 0);
                // mulai jauh dari atas, lalu turun mendekat
                p.teleport(KillAnim.camera(focus, angle, Math.max(6, 11 - now * 0.08), Math.max(2, 6 - now * 0.06)));
            }
        }, 1L, 1L));
    }

    private Player watcher(UUID id) {
        Player p = Bukkit.getPlayer(id);
        return p != null && !p.isDead() && plugin.hasSession(p) && p.getGameMode() == GameMode.SPECTATOR ? p : null;
    }

    void endIntro(boolean purge) {
        BukkitTask task = intros.remove(purge);
        if (task != null) task.cancel();
        List<Scene> stages = introScenes.remove(purge);
        if (stages != null) stages.forEach(Scene::shatter);
        List<Entity> old = introFigures.remove(purge);
        if (old != null) old.forEach(Entity::remove);
        Map<UUID, Location> back = introBack.remove(purge);
        if (back == null) return;
        back.values().forEach(at -> at.getChunk().removePluginChunkTicket(plugin));
        back.forEach((id, location) -> {
            Player p = watcher(id);
            if (p != null) {
                p.teleport(location);
                p.setGameMode(GameMode.SURVIVAL);
            }
        });
    }

    // ---------- Kamera pemenang ----------

    long endDelay() { return flag("cinematic", true) ? 190L : 100L; }

    // true jika kamera sinematik dijalankan
    boolean win(boolean purge, World w, UUID id) {
        if (id == null) return false;
        Map<UUID, Integer> team = teams.getOrDefault(purge, Map.of());
        Integer t = team.get(id);
        List<UUID> winners = new ArrayList<>(List.of(id));
        team.forEach((member, n) -> { if (n.equals(t) && !member.equals(id)) winners.add(member); });
        winners.forEach(member -> add(member, "wins"));
        // ketua di tengah barisan
        if (purge) {
            for (UUID leader : approved) {
                if (winners.remove(leader)) winners.add(0, leader);
            }
        }
        String label = names(purge, id);
        if (winners.size() > 1) {
            for (Player p : w.getPlayers()) p.sendMessage(mm("<gold>Tim pemenang: <white>" + label));
        }
        if (!flag("cinematic", true)) return false;

        Player lead = Bukkit.getPlayer(winners.get(0));
        Player last = Bukkit.getPlayer(id);
        Player anchor = lead != null && !lead.isDead() && lead.getGameMode() != GameMode.SPECTATOR
            && lead.getWorld().equals(w) ? lead : last;
        if (anchor == null || anchor.isDead() || !anchor.getWorld().equals(w)) return false;
        Location center = anchor.getLocation();
        center.setPitch(0);
        stopCamera(purge);

        List<Entity> spawned = new ArrayList<>();
        List<Doll> dolls = new ArrayList<>();
        List<Location> spots = new ArrayList<>();
        List<Boolean> livings = new ArrayList<>();
        double facing = Math.toRadians(center.getYaw() + 90);
        Vector forward = new Vector(Math.cos(facing), 0, Math.sin(facing));
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        double[] offsets = {0, 1.7, -1.7, 3.4, -3.4};
        for (int i = 0; i < winners.size(); i++) {
            Player member = Bukkit.getPlayer(winners.get(i));
            if (member == null) continue;
            boolean living = !member.isDead() && member.getGameMode() != GameMode.SPECTATOR;
            // ketua paling depan, anggota lain sedikit di belakang
            Location at = center.clone().add(right.clone().multiply(offsets[i % offsets.length]))
                .add(forward.clone().multiply(i == 0 ? 0 : -0.8)).add(0, living ? 0 : 1.2, 0);
            ItemStack hand = living ? member.getInventory().getItemInMainHand() : null;
            if (living && hand.getType().isAir()) hand = new ItemStack(Material.DIAMOND_SWORD);
            Doll doll = new Doll(at, member, hand, living ? Color.fromRGB(25, 25, 25) : Color.fromRGB(120, 120, 130));
            doll.stand.customName(mm(living ? "<red><bold>" + member.getName() : "<gray>☠ " + member.getName()));
            doll.stand.setCustomNameVisible(true);
            spawned.add(doll.stand);
            dolls.add(doll);
            spots.add(at);
            livings.add(living);
        }
        figures.put(purge, spawned);

        List<UUID> viewers = new ArrayList<>();
        for (UUID member : rosters.getOrDefault(purge, Set.of())) {
            Player p = Bukkit.getPlayer(member);
            if (p == null || p.isDead() || !p.getWorld().equals(w)) continue;
            viewers.add(member);
            p.setGameMode(GameMode.SPECTATOR);
            p.showTitle(Title.title(mm("<gradient:#ffd700:#ff8c00><bold>PEMENANG"), mm("<white>" + label),
                Title.Times.times(Duration.ofMillis(800), Duration.ofSeconds(6), Duration.ofSeconds(1))));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        }

        int[] tick = {0};
        cameras.put(purge, Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            int now = tick[0]++;
            if (now >= 182) {
                stopCamera(purge);
                return;
            }
            for (int i = 0; i < dolls.size(); i++) {
                Doll doll = dolls.get(i);
                Location spot = spots.get(i);
                double breathe = Math.sin(now / 9.0 + i) * 2.5;
                if (!livings.get(i)) { // arwah anggota yang gugur melayang
                    Location at = spot.clone().add(0, Math.sin(now / 10.0 + i) * 0.25, 0);
                    doll.pose(Doll.COLD, 0.1);
                    doll.stand.teleport(at);
                    if (now % 4 == 0) w.spawnParticle(Particle.SOUL, at.clone().add(0, 0.8, 0), 2, 0.25, 0.5, 0.25, 0.01);
                    continue;
                }
                // berjalan maju dari belakang, berhenti, lalu berpose
                double walk = 1 - Lens.ease(now / 45.0);
                doll.stand.teleport(spot.clone().subtract(forward.clone().multiply(walk * 3)));
                double[] pose;
                if (now < 42) pose = (now / 7 + i) % 2 == 0 ? Doll.STEP_R : Doll.STEP_L;
                else if (now < 62 + i * 8) pose = Doll.COLD;
                else pose = i == 0 ? Doll.RAISE : i % 2 == 1 ? Doll.KNEEL : Doll.SHOULDER;
                double[] alive = pose.clone();
                alive[0] += breathe;
                alive[6] += breathe;
                doll.pose(alive, now < 42 ? 0.3 : 0.14);
                if (i != 0 && now >= 62 + i * 8 && i % 2 == 1) {
                    doll.stand.teleport(spot.clone().subtract(0, 0.4 * Lens.ease((now - 62 - i * 8) / 10.0), 0));
                }
            }
            if (now == 70) { // ketua mengangkat senjata, petir menyambar di belakang
                Location behind = center.clone().subtract(forward.clone().multiply(4));
                w.strikeLightningEffect(behind);
                w.spawnParticle(Particle.LARGE_SMOKE, center, 120, 2, 0.3, 2, 0.05);
            }
            if (now % 3 == 0) w.spawnParticle(Particle.ASH, center.clone().add(0, 2, 0), 40, 4, 2, 4, 0);

            // kamera: rendah dari depan, mengitari, lalu naik menjauh
            double angle = facing - 0.9 + 1.8 * Lens.ease(now / 182.0);
            double distance = 7.5 - 3.3 * Lens.ease(now / 80.0) + 4 * Lens.ease((now - 128) / 54.0);
            double height = -0.3 + 0.9 * Lens.ease((now - 55) / 60.0) + 2.8 * Lens.ease((now - 128) / 54.0);
            Location eye = KillAnim.camera(center.clone().add(0, 1.3, 0), angle, distance, height);
            for (UUID viewer : viewers) {
                Player p = watcher(viewer);
                if (p != null) lens.look(p, eye);
            }
        }, 1L, 1L));
        return true;
    }

    // Java melihat mannequin, Bedrock melihat armor stand berkepala pemain
    private Entity figure(Location at, Player member, boolean living, boolean bedrock) {
        Class<? extends LivingEntity> type = bedrock ? ArmorStand.class : Mannequin.class;
        return at.getWorld().spawn(at, type, e -> {
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            e.addScoreboardTag("zuyaevent");
            e.setInvulnerable(true);
            e.setGravity(false);
            e.customName(mm(living ? "<green><bold>" + member.getName() : "<gray>☠ " + member.getName()));
            e.setCustomNameVisible(true);
            if (e instanceof Mannequin m) {
                m.setProfile(ResolvableProfile.resolvableProfile(member.getPlayerProfile()));
                m.setImmovable(true);
                m.setDescription(null);
            }
            EntityEquipment gear = e.getEquipment();
            if (living) {
                gear.setArmorContents(member.getInventory().getArmorContents());
                gear.setItemInMainHand(member.getInventory().getItemInMainHand());
            }
            if (e instanceof ArmorStand stand) {
                stand.setArms(true);
                stand.setBasePlate(false);
                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                head.editMeta(SkullMeta.class, meta -> meta.setOwningPlayer(member));
                gear.setHelmet(head);
            }
        });
    }

    private void stopCamera(boolean purge) {
        rosters.getOrDefault(purge, Set.of()).forEach(id -> lens.release(id, Bukkit.getPlayer(id)));
        BukkitTask task = cameras.remove(purge);
        if (task != null) task.cancel();
        List<Entity> old = figures.remove(purge);
        if (old != null) old.forEach(Entity::remove);
    }

    void end(boolean purge) {
        endIntro(purge);
        stopCamera(purge);
        rosters.getOrDefault(purge, Set.of()).forEach(id -> {
            shield.remove(id);
            hits.remove(id);
        });
        rosters.remove(purge);
        teams.remove(purge);
        if (purge) {
            purgeTeams.clear();
            approved.clear();
        }
    }

    // ---------- Daftar tim The Purge ----------

    private static final class TeamGui implements InventoryHolder {
        private final UUID leader;
        private final Set<UUID> picked = new LinkedHashSet<>();
        private final Map<Integer, UUID> slots = new HashMap<>();
        private Inventory inventory;

        private TeamGui(UUID leader) { this.leader = leader; }

        @Override
        public Inventory getInventory() { return inventory; }
    }

    void purgeChoice(Player p) {
        show(p, "<red><bold>THE PURGE", List.of(
            button("<green>⚔ Gabung arena", () -> plugin.join(p, "purge")),
            button("<aqua>👥 Daftar tim (ketua)", () -> openTeam(p))
        ));
    }

    private UUID teamOf(UUID member) {
        return purgeTeams.entrySet().stream().filter(e -> e.getValue().contains(member))
            .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    private void openTeam(Player p) {
        UUID current = teamOf(p.getUniqueId());
        if (current != null && !current.equals(p.getUniqueId())) {
            p.sendMessage(mm("<red>Kamu sudah jadi anggota tim lain."));
            return;
        }
        TeamGui gui = new TeamGui(p.getUniqueId());
        gui.picked.addAll(purgeTeams.getOrDefault(p.getUniqueId(), Set.of()));
        gui.picked.remove(p.getUniqueId());
        gui.inventory = Bukkit.createInventory(gui, 54, mm("Pilih anggota tim"));
        draw(gui);
        p.openInventory(gui.inventory);
    }

    private void draw(TeamGui gui) {
        gui.inventory.clear();
        gui.slots.clear();
        int slot = 0;
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.getUniqueId().equals(gui.leader) || slot >= 45) continue;
            UUID owner = teamOf(other.getUniqueId());
            boolean taken = owner != null && !owner.equals(gui.leader);
            boolean picked = gui.picked.contains(other.getUniqueId());
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            head.editMeta(SkullMeta.class, meta -> {
                meta.setOwningPlayer(other);
                meta.displayName(mm((taken ? "<red>" : picked ? "<green>✔ " : "<white>") + other.getName()));
            });
            gui.slots.put(slot, other.getUniqueId());
            gui.inventory.setItem(slot++, head);
        }
        ItemStack send = new ItemStack(Material.LIME_CONCRETE);
        send.editMeta(meta -> meta.displayName(mm("<green>Kirim tim (" + (gui.picked.size() + 1) + "/" + num("team-max", 5) + ")")));
        gui.inventory.setItem(49, send);
    }

    @EventHandler
    public void onTeamClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof TeamGui gui)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.getUniqueId().equals(gui.leader)) return;
        UUID target = gui.slots.get(e.getRawSlot());
        if (target != null) {
            UUID owner = teamOf(target);
            if (owner != null && !owner.equals(gui.leader)) return;
            if (!gui.picked.remove(target)) {
                if (gui.picked.size() + 1 >= num("team-max", 5)) return;
                gui.picked.add(target);
            }
            draw(gui);
        } else if (e.getRawSlot() == 49) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                p.closeInventory();
                submit(p, gui.picked);
            });
        }
    }

    @EventHandler
    public void onTeamDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof TeamGui) e.setCancelled(true);
    }

    private void submit(Player leader, Set<UUID> picked) {
        if (rosters.containsKey(true) || intros.containsKey(true)) {
            leader.sendMessage(mm("<red>The Purge sudah dimulai."));
            return;
        }
        Set<UUID> members = new LinkedHashSet<>();
        members.add(leader.getUniqueId());
        for (UUID id : picked) {
            UUID owner = teamOf(id);
            if (owner == null || owner.equals(leader.getUniqueId())) members.add(id);
        }
        if (members.size() < 2) {
            leader.sendMessage(mm("<red>Pilih minimal satu anggota."));
            return;
        }
        purgeTeams.put(leader.getUniqueId(), members);
        approved.remove(leader.getUniqueId());
        for (UUID id : members) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.sendMessage(mm("<aqua>Kamu didaftarkan ke tim " + leader.getName()
                + ". Tunggu admin, lalu gabung lewat /event."));
        }
        for (Player admin : Bukkit.getOnlinePlayers()) {
            if (admin.hasPermission("zuyaevent.admin")) admin.sendMessage(mm("<yellow>Tim baru menunggu: " + leader.getName()));
        }
    }

    private void reviewTeams(Player p) {
        if (!p.hasPermission("zuyaevent.admin")) return;
        List<ActionButton> buttons = new ArrayList<>();
        purgeTeams.forEach((leader, members) -> {
            String name = Bukkit.getOfflinePlayer(leader).getName();
            List<String> all = members.stream().map(id -> String.valueOf(Bukkit.getOfflinePlayer(id).getName())).toList();
            p.sendMessage(mm("<gray>Tim " + name + ": <white>" + String.join(", ", all)));
            buttons.add(button((approved.contains(leader) ? "<green>✔ Diterima: " : "<yellow>Terima: ") + name, () -> {
                if (purgeTeams.containsKey(leader)) approved.add(leader);
                reviewTeams(p);
            }));
            buttons.add(button("<red>✖ Tolak: " + name, () -> {
                purgeTeams.remove(leader);
                approved.remove(leader);
                reviewTeams(p);
            }));
        });
        buttons.add(button("<gray>← Kembali", () -> menu(p)));
        show(p, "<aqua><bold>TIM THE PURGE", buttons);
    }

    // ---------- Menu ----------

    void menu(Player p) {
        if (!p.hasPermission("zuyaevent.admin")) return;
        int size = num("team-size", 1);
        int max = num("team-max", 5);
        int protect = num("protect-seconds", 30);
        show(p, "<light_purple><bold>FITUR EKSTRA", List.of(
            button("Tim UHC: <aqua>" + (size == 1 ? "Solo" : size == 2 ? "Duo" : size == 3 ? "Trio" : size + " orang"),
                () -> cycle(p, "team-size", size % 5 + 1)),
            button("Maks tim Purge: <aqua>" + max, () -> cycle(p, "team-max", max >= 5 ? 2 : max + 1)),
            button("<aqua>👥 Persetujuan tim Purge", () -> reviewTeams(p)),
            toggle(p, "friendly-fire", "Friendly fire", false),
            toggle(p, "combat-log", "Combat log", true),
            button("Kebal awal: <aqua>" + protect + " dtk", () -> cycle(p, "protect-seconds", protect >= 60 ? 0 : protect + 15)),
            button("Purge: <aqua>" + (flag("purge-spread", true) ? "Sebar" : "Satu titik"),
                () -> cycle(p, "purge-spread", !flag("purge-spread", true))),
            toggle(p, "cinematic", "Kamera sinematik", true),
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
