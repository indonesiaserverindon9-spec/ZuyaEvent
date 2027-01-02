package id.zuya.event;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.datacomponent.item.BlocksAttacks;
import io.papermc.paper.datacomponent.item.blocksattacks.DamageReduction;
import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Bed;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.*;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// Bed Wars: /bedwars join|leave, admin: /bedwars set ... start stop status
final class BedWars implements Listener, TabExecutor {

    enum Team {
        MERAH("red", Material.RED_WOOL, Color.RED),
        BIRU("blue", Material.BLUE_WOOL, Color.BLUE),
        HIJAU("green", Material.LIME_WOOL, Color.LIME),
        KUNING("yellow", Material.YELLOW_WOOL, Color.YELLOW),
        AQUA("aqua", Material.CYAN_WOOL, Color.AQUA),
        PINK("light_purple", Material.PINK_WOOL, Color.FUCHSIA),
        ABU("gray", Material.GRAY_WOOL, Color.GRAY),
        PUTIH("white", Material.WHITE_WOOL, Color.WHITE);

        final String tag;
        final Material wool;
        final Color color;

        Team(String tag, Material wool, Color color) {
            this.tag = tag;
            this.wool = wool;
            this.color = color;
        }

        String nama() { return "<" + tag + ">" + name() + "</" + tag + ">"; }
    }

    enum Mode {
        SOLO(1), DUO(2), TRIO(3), SQUAD(4);

        final int size;

        Mode(int size) { this.size = size; }
    }

    private static final class Data {
        Team team;
        int armor; // 0 kulit, 1 rantai, 2 besi, 3 diamond
        boolean shears, pickaxe, axe, out;
        int respawn; // detik tersisa; 0 = hidup
        UUID lastHit;
        long lastHitAt;
        Location ground; // pijakan terakhir, untuk animasi saat jatuh ke void
    }

    private static final class TeamState {
        boolean bed = true;
        int sharp, prot, forge, haste;
    }

    private record Offer(int slot, String name, Material icon, int amount, Material money, int price, String key) {}

    private static final Material IRON = Material.IRON_INGOT, GOLD = Material.GOLD_INGOT,
        DIAMOND = Material.DIAMOND, EMERALD = Material.EMERALD;

    private static final List<Offer> OFFERS = List.of(
        new Offer(0, "Wool", Material.WHITE_WOOL, 16, IRON, 4, "wool"),
        new Offer(1, "Papan Kayu", Material.OAK_PLANKS, 16, GOLD, 4, "block"),
        new Offer(2, "End Stone", Material.END_STONE, 12, IRON, 24, "block"),
        new Offer(3, "Obsidian", Material.OBSIDIAN, 4, EMERALD, 4, "block"),
        new Offer(4, "Tangga", Material.LADDER, 8, IRON, 4, "block"),
        new Offer(5, "TNT", Material.TNT, 1, GOLD, 4, "block"),
        new Offer(6, "Fireball", Material.FIRE_CHARGE, 1, IRON, 40, "item"),
        new Offer(7, "Ender Pearl", Material.ENDER_PEARL, 1, EMERALD, 4, "item"),
        new Offer(8, "Golden Apple", Material.GOLDEN_APPLE, 1, GOLD, 3, "item"),
        new Offer(9, "Pedang Batu", Material.STONE_SWORD, 1, IRON, 10, "sword"),
        new Offer(10, "Pedang Besi", Material.IRON_SWORD, 1, GOLD, 7, "sword"),
        new Offer(11, "Pedang Diamond", Material.DIAMOND_SWORD, 1, EMERALD, 4, "sword"),
        new Offer(12, "Stick Knockback", Material.STICK, 1, GOLD, 5, "stick"),
        new Offer(13, "Busur", Material.BOW, 1, GOLD, 12, "item"),
        new Offer(14, "Panah", Material.ARROW, 8, GOLD, 2, "item"),
        new Offer(15, "Kaca Anti Ledak", Material.GLASS, 4, IRON, 12, "block"),
        new Offer(24, "Ramuan Speed", Material.POTION, 1, EMERALD, 1, "potion-speed"),
        new Offer(25, "Ramuan Lompat", Material.POTION, 1, EMERALD, 1, "potion-jump"),
        new Offer(26, "Ramuan Tembus Pandang", Material.POTION, 1, EMERALD, 2, "potion-invis"),
        new Offer(18, "Armor Rantai", Material.CHAINMAIL_BOOTS, 1, IRON, 40, "armor1"),
        new Offer(19, "Armor Besi", Material.IRON_BOOTS, 1, GOLD, 12, "armor2"),
        new Offer(20, "Armor Diamond", Material.DIAMOND_BOOTS, 1, EMERALD, 6, "armor3"),
        new Offer(21, "Gunting", Material.SHEARS, 1, IRON, 20, "shears"),
        new Offer(22, "Beliung", Material.IRON_PICKAXE, 1, GOLD, 3, "pickaxe"),
        new Offer(23, "Kapak", Material.IRON_AXE, 1, GOLD, 3, "axe"),
        new Offer(36, "Tim: Sharpness", Material.IRON_SWORD, 1, DIAMOND, 4, "up-sharp"),
        new Offer(37, "Tim: Protection", Material.IRON_CHESTPLATE, 1, DIAMOND, 4, "up-prot"),
        new Offer(38, "Tim: Forge", Material.FURNACE, 1, DIAMOND, 4, "up-forge"),
        new Offer(39, "Tim: Haste", Material.GOLDEN_PICKAXE, 1, DIAMOND, 4, "up-haste"));

    private static final class Shop implements InventoryHolder {
        Inventory inventory;

        @Override
        public Inventory getInventory() { return inventory; }
    }

    private final ZuyaEvent plugin;
    private final Map<UUID, Data> players = new LinkedHashMap<>();
    private final Map<Team, TeamState> teams = new EnumMap<>(Team.class);
    private final Set<Location> placed = new HashSet<>();
    private final List<Entity> spawned = new ArrayList<>();
    private boolean running;
    // Regu: semua anggota menunjuk ke set yang sama. Undangan: diundang -> pengundang
    private final Map<UUID, Set<UUID>> parties = new HashMap<>();
    private final Map<UUID, UUID> invites = new HashMap<>();
    // Speed bridge: sampai tick berapa pemain dianggap masih menekan tombol pasang
    private final Map<UUID, Integer> bridging = new HashMap<>();
    private final Map<UUID, Vector> heading = new HashMap<>();
    private int countdown = -1, seconds, ending = -1;

    BedWars(ZuyaEvent plugin) {
        this.plugin = plugin;
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::second, 20L, 20L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::watch, 5L, 5L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::bridge, 1L, 1L);
    }

    boolean playing(Player p) { return players.containsKey(p.getUniqueId()); }

    boolean isArena(World w) {
        Location lobby = spot("lobby");
        if (lobby != null && w.equals(lobby.getWorld())) return true;
        for (Team team : Team.values()) {
            Location l = spot(team, "spawn");
            if (l != null && w.equals(l.getWorld())) return true;
        }
        return false;
    }

    private static Component mm(String text) { return MiniMessage.miniMessage().deserialize(text); }

    private Location spot(String key) {
        Location l = plugin.getConfig().getLocation("bedwars." + key);
        return l != null && l.isWorldLoaded() ? l : null;
    }

    private Location spot(Team team, String key) { return spot("team." + team.name() + "." + key); }

    private List<Team> readyTeams() {
        return Arrays.stream(Team.values())
            .filter(t -> spot(t, "spawn") != null && spot(t, "bed") != null).toList();
    }

    private List<Player> online() {
        return players.keySet().stream().map(Bukkit::getPlayer).filter(Objects::nonNull).toList();
    }

    private void all(String text) { online().forEach(p -> p.sendMessage(mm(text))); }

    private static void title(Player p, String big, String small) {
        p.showTitle(Title.title(mm(big), mm(small),
            Title.Times.times(Duration.ZERO, Duration.ofMillis(1200), Duration.ofMillis(300))));
    }

    // ---------- Menu, mode, hidup/mati ----------

    boolean enabled() { return plugin.getConfig().getBoolean("bedwars.enabled", false); }

    private Mode mode() {
        String saved = plugin.getConfig().getString("bedwars.mode", "SOLO");
        for (Mode m : Mode.values()) {
            if (m.name().equals(saved)) return m;
        }
        return Mode.SOLO;
    }

    private int capacity() { return readyTeams().size() * mode().size; }

    private static boolean admin(Player p) { return p.hasPermission("zuyaevent.admin"); }

    // Tombol mode: langsung ke tempat tunggu
    private void choose(Player p, Mode m, boolean byAdmin) {
        if (!enabled()) {
            p.sendMessage(mm("<red>Bed Wars sedang dimatikan."));
            return;
        }
        if (running) {
            p.sendMessage(mm("<red>Bed Wars sedang berjalan."));
            return;
        }
        if (m != mode()) {
            if (!byAdmin && !players.isEmpty()) {
                p.sendMessage(mm("<red>Antrian sekarang mode " + mode().name() + "."));
                return;
            }
            if (players.size() > readyTeams().size() * m.size) {
                p.sendMessage(mm("<red>Antrian terlalu ramai untuk mode itu."));
                return;
            }
            plugin.getConfig().set("bedwars.mode", m.name());
            plugin.saveConfig();
            countdown = -1;
            parties.clear();
            invites.clear();
        }
        if (!playing(p)) join(p);
        if (byAdmin && playing(p)) {
            Bukkit.broadcast(mm("<yellow><bold>BED WARS " + m.name() + "</bold> <gray>dibuka! "
                + "<click:run_command:'/bedwars'><green>[GABUNG]</click> <gray>atau ketik /bedwars"));
        }
    }

    void playerMenu(Player p) {
        List<ActionButton> buttons = new ArrayList<>();
        for (Mode m : Mode.values()) {
            String here = m == mode() && !players.isEmpty() ? " <gray>(" + players.size() + "/" + capacity() + ")" : "";
            buttons.add(ZuyaEvent.button("<green>" + m.name() + here, (v, a) -> choose(p, m, false)));
        }
        if (playing(p) && !running && mode().size > 1) {
            buttons.add(ZuyaEvent.button("<aqua>👥 Undang teman", (v, a) -> inviteMenu(p)));
        }
        if (playing(p)) buttons.add(ZuyaEvent.button("<red>Keluar", (v, a) -> leave(p)));
        ZuyaEvent.menu(p, "<gold><bold>BED WARS", buttons, 2);
    }

    void adminMenu(Player p) {
        if (!admin(p)) return;
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(ZuyaEvent.button("Bed Wars: " + (enabled() ? "<green>ON" : "<red>OFF"), (v, a) -> {
            if (!admin(p)) return;
            boolean on = !enabled();
            if (!on) stop();
            plugin.getConfig().set("bedwars.enabled", on);
            plugin.saveConfig();
            adminMenu(p);
        }));
        for (Mode m : Mode.values()) {
            buttons.add(ZuyaEvent.button((m == mode() ? "<aqua>● " : "<gray>○ ") + m.name(), (v, a) -> {
                if (admin(p)) choose(p, m, true);
            }));
        }
        buttons.add(ZuyaEvent.button("<green>▶ Mulai (" + players.size() + "/" + capacity() + ")", (v, a) -> {
            if (admin(p)) start(p);
        }));
        buttons.add(ZuyaEvent.button("<red>■ Stop", (v, a) -> {
            if (admin(p)) stop();
        }));
        buttons.add(ZuyaEvent.button("<yellow>⚙ Setup arena", (v, a) -> setupMenu(p)));
        buttons.add(ZuyaEvent.button("<gray>← Kembali", (v, a) -> plugin.adminMenu(p)));
        ZuyaEvent.menu(p, "<gold><bold>ADMIN BED WARS", buttons, 2);
    }

    private void start(Player p) {
        if (!enabled()) p.sendMessage(mm("<red>Bed Wars sedang dimatikan."));
        else if (running || countdown >= 0) p.sendMessage(mm("<red>Sudah jalan."));
        else if (players.size() < 2) p.sendMessage(mm("<red>Minimal 2 pemain."));
        else countdown = 5;
    }

    // ---------- Regu dan undangan ----------

    private Set<UUID> party(UUID id) { return parties.getOrDefault(id, Set.of(id)); }

    private void dropParty(UUID id) {
        invites.remove(id);
        invites.values().removeIf(id::equals);
        Set<UUID> group = parties.remove(id);
        if (group == null) return;
        group.remove(id);
        if (group.size() == 1) parties.remove(group.iterator().next());
    }

    private void inviteMenu(Player p) {
        if (!playing(p) || running || mode().size < 2) {
            p.sendMessage(mm("<red>Undang teman hanya di tempat tunggu, mode Duo/Trio/Squad."));
            return;
        }
        List<ActionButton> buttons = new ArrayList<>();
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other == p || party(p.getUniqueId()).contains(other.getUniqueId())) continue;
            buttons.add(ZuyaEvent.button("<aqua>+ " + other.getName(), (v, a) -> invite(p, other)));
        }
        if (buttons.isEmpty()) p.sendMessage(mm("<gray>Tidak ada pemain yang bisa diundang."));
        else ZuyaEvent.menu(p, "<gold><bold>UNDANG TEMAN", buttons, 2);
    }

    private void invite(Player from, Player to) {
        String problem = running || !playing(from) ? "Undangan hanya di tempat tunggu."
            : to == null || !to.isOnline() || to == from ? "Pemain tidak ditemukan."
            : party(from.getUniqueId()).size() >= mode().size ? "Regumu sudah penuh."
            : party(to.getUniqueId()).size() > 1 ? "Dia sudah punya regu."
            : null;
        if (problem != null) {
            from.sendMessage(mm("<red>" + problem));
            return;
        }
        invites.put(to.getUniqueId(), from.getUniqueId());
        from.sendMessage(mm("<green>Undangan dikirim ke " + to.getName() + "."));
        to.sendMessage(mm("<yellow>" + from.getName() + " mengajakmu satu tim Bed Wars. "
            + "<click:run_command:'/bedwars accept'><green>[TERIMA]</click> "
            + "<click:run_command:'/bedwars decline'><red>[TOLAK]</click> <gray>(/bedwars accept)"));
        inviteDialog(to, from.getName());
    }

    private void inviteDialog(Player to, String from) {
        ZuyaEvent.menu(to, "<gold>" + from + " mengajakmu satu tim", List.of(
            ZuyaEvent.button("<green>✔ Terima", (v, a) -> answer(to, true)),
            ZuyaEvent.button("<red>✘ Tolak", (v, a) -> answer(to, false))), 2);
    }

    private void answer(Player p, boolean accept) {
        UUID id = p.getUniqueId();
        UUID from = invites.remove(id);
        Player host = from == null ? null : Bukkit.getPlayer(from);
        if (host == null || !playing(host) || running) {
            p.sendMessage(mm("<red>Tidak ada undangan yang berlaku."));
            return;
        }
        if (!accept) {
            host.sendMessage(mm("<red>" + p.getName() + " menolak undanganmu."));
            return;
        }
        if (party(from).size() >= mode().size || party(id).size() > 1) {
            p.sendMessage(mm("<red>Regu sudah penuh atau kamu sudah punya regu."));
            return;
        }
        if (!playing(p)) join(p);
        if (!playing(p)) return;
        Set<UUID> group = parties.computeIfAbsent(from, k -> new LinkedHashSet<>(List.of(k)));
        group.add(id);
        parties.put(id, group);
        for (UUID member : group) {
            Player m = Bukkit.getPlayer(member);
            if (m != null) m.sendMessage(mm("<green>" + p.getName() + " masuk regu (" + group.size() + "/" + mode().size + ")"));
        }
    }

    // Regu dulu, lalu pemain sendiri; tiap kelompok masuk ke tim yang paling sepi
    private Map<UUID, Team> assign(List<Team> ready) {
        int size = mode().size;
        int used = Math.min(ready.size(), Math.max(2, (players.size() + size - 1) / size));
        List<List<UUID>> groups = new ArrayList<>();
        Set<UUID> done = new HashSet<>();
        List<UUID> ids = new ArrayList<>(players.keySet());
        Collections.shuffle(ids);
        for (UUID id : ids) {
            if (done.contains(id)) continue;
            List<UUID> group = new ArrayList<>(party(id).stream().filter(players::containsKey).toList());
            done.addAll(group);
            groups.add(group);
        }
        groups.sort((a, b) -> b.size() - a.size());
        List<List<UUID>> filled = new ArrayList<>();
        for (int i = 0; i < used; i++) filled.add(new ArrayList<>());
        for (List<UUID> group : groups) {
            List<UUID> best = filled.stream().min(Comparator.comparingInt(List::size)).orElseThrow();
            if (best.size() + group.size() > size && filled.size() < ready.size()) {
                best = new ArrayList<>();
                filled.add(best);
            }
            if (best.size() + group.size() <= size) {
                best.addAll(group);
                continue;
            }
            for (UUID id : group) { // tidak muat: terpaksa dipisah
                filled.stream().min(Comparator.comparingInt(List::size)).orElseThrow().add(id);
            }
        }
        Map<UUID, Team> result = new HashMap<>();
        for (int i = 0; i < filled.size(); i++) {
            for (UUID id : filled.get(i)) result.put(id, ready.get(i));
        }
        return result;
    }

    // ---------- Setup arena lewat menu ----------

    private void setupMenu(Player p) {
        if (!admin(p) || running) return;
        List<ActionButton> buttons = new ArrayList<>();
        for (String[] b : new String[][] {{"lobby", "⌂ Tempat tunggu"}, {"diamond", "◆ Generator diamond"},
                {"emerald", "◆ Generator emerald"}}) {
            buttons.add(ZuyaEvent.button("<aqua>" + b[1], (v, a) -> {
                if (!admin(p)) return;
                set(p, new String[] {"set", b[0]});
                setupMenu(p);
            }));
        }
        buttons.add(ZuyaEvent.button("<red>Hapus diamond & emerald", (v, a) -> {
            if (!admin(p)) return;
            for (int i = 1; i <= 8; i++) {
                plugin.getConfig().set("bedwars.diamond." + i, null);
                plugin.getConfig().set("bedwars.emerald." + i, null);
            }
            plugin.saveConfig();
            setupMenu(p);
        }));
        for (Team team : Team.values()) {
            String ready = spot(team, "spawn") != null && spot(team, "bed") != null ? " <green>✔" : "";
            buttons.add(ZuyaEvent.button("Tim " + team.nama() + ready, (v, a) -> teamSetup(p, team)));
        }
        buttons.add(ZuyaEvent.button("<gray>← Kembali", (v, a) -> adminMenu(p)));
        ZuyaEvent.menu(p, "<gold><bold>SETUP ARENA", buttons, 2);
    }

    private void teamSetup(Player p, Team team) {
        if (!admin(p) || running) return;
        List<ActionButton> buttons = new ArrayList<>();
        for (String[] b : new String[][] {{"spawn", "Set spawn"}, {"bed", "Set bed (lihat bednya)"},
                {"shop", "Set villager shop"}, {"gen", "Set generator iron & gold"}}) {
            buttons.add(ZuyaEvent.button("<aqua>" + b[1], (v, a) -> {
                if (!admin(p)) return;
                set(p, new String[] {"set", b[0], team.name()});
                teamSetup(p, team);
            }));
        }
        buttons.add(ZuyaEvent.button("<gray>← Kembali", (v, a) -> setupMenu(p)));
        ZuyaEvent.menu(p, "<bold>TIM " + team.nama(), buttons, 1);
    }

    // ---------- Speed bridge ala Bedrock ----------

    // Tahan tombol pasang sambil jalan: block tersambung sendiri di depan kaki
    private void bridge() {
        if (!running) return;
        int now = Bukkit.getCurrentTick();
        for (Map.Entry<UUID, Integer> entry : bridging.entrySet()) {
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p == null || entry.getValue() < now || !playing(p) || p.getGameMode() != GameMode.SURVIVAL) continue;
            ItemStack hand = p.getInventory().getItemInMainHand();
            if (!buildable(hand.getType())) continue;
            Location at = p.getLocation();
            Vector dir = heading.getOrDefault(entry.getKey(), at.getDirection());
            Block support = at.clone().subtract(0, 0.5, 0).getBlock();
            if (!support.getType().isSolid()) continue;
            BlockFace face = Math.abs(dir.getX()) > Math.abs(dir.getZ())
                ? (dir.getX() > 0 ? BlockFace.EAST : BlockFace.WEST)
                : (dir.getZ() > 0 ? BlockFace.SOUTH : BlockFace.NORTH);
            Block next = support.getRelative(face);
            if (!next.getType().isAir() || protectedArea(next.getLocation().add(0.5, 0, 0.5))) continue;
            next.setType(hand.getType());
            placed.add(next.getLocation());
            hand.setAmount(hand.getAmount() - 1);
            p.swingMainHand();
            p.getWorld().playSound(next.getLocation(), next.getBlockData().getSoundGroup().getPlaceSound(), 1f, 1f);
        }
    }

    private static boolean buildable(Material m) {
        return m.isBlock() && m.isSolid() && m != Material.TNT;
    }

    @EventHandler
    public void onBridgeHold(PlayerInteractEvent e) {
        ItemStack item = e.getItem();
        if (!running || !playing(e.getPlayer()) || item == null || !buildable(item.getType())
                || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
        bridging.put(e.getPlayer().getUniqueId(), Bukkit.getCurrentTick() + 6);
    }

    @EventHandler
    public void onBridgeMove(PlayerMoveEvent e) {
        if (!running || !playing(e.getPlayer())) return;
        Vector step = e.getTo().toVector().subtract(e.getFrom().toVector()).setY(0);
        if (step.lengthSquared() > 0.001) heading.put(e.getPlayer().getUniqueId(), step);
    }

    // ---------- Gabung, mulai, selesai ----------

    private void join(Player p) {
        String problem = !enabled() ? "Bed Wars sedang dimatikan."
            : playing(p) ? "Kamu sudah ikut."
            : running ? "Bed Wars sedang berjalan."
            : plugin.hasSession(p) ? "Keluar dulu dari event lain (/event keluar)."
            : spot("lobby") == null || readyTeams().size() < 2 ? "Arena belum siap (lobby dan minimal 2 tim)."
            : spot("lobby").getWorld().equals(Bukkit.getWorlds().get(0)) ? "Arena tidak boleh di world utama."
            : players.size() >= capacity() ? "Tempat penuh."
            : p.isDead() ? "Respawn dulu." : null;
        if (problem != null) {
            p.sendMessage(mm("<red>" + problem));
            return;
        }
        p.leaveVehicle();
        if (!plugin.saveSession(p)) {
            p.sendMessage(mm("<red>Gagal menyimpan barang, coba lagi."));
            return;
        }
        players.put(p.getUniqueId(), new Data());
        plugin.clear(p);
        if (!p.teleport(spot("lobby"))) {
            leave(p);
            return;
        }
        p.setGameMode(GameMode.ADVENTURE);
        all("<yellow>" + p.getName() + " <gray>ikut Bed Wars " + mode().name()
            + " (" + players.size() + "/" + capacity() + ")");
        if (players.size() >= capacity() && countdown < 0) countdown = 10; // penuh: mulai sendiri
    }

    void leave(Player p) {
        if (players.remove(p.getUniqueId()) == null) return;
        dropParty(p.getUniqueId());
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        plugin.restore(p);
        if (running) checkWin();
    }

    private void begin() {
        List<Team> ready = readyTeams();
        clearArena();
        teams.clear();
        List<Player> list = new ArrayList<>(online());
        Map<UUID, Team> chosen = assign(ready);
        for (Player p : list) {
            Team team = chosen.get(p.getUniqueId());
            players.get(p.getUniqueId()).team = team;
            teams.computeIfAbsent(team, t -> new TeamState());
        }
        invites.clear();
        bridging.clear();
        running = true;
        seconds = 0;
        ending = -1;
        for (Team team : teams.keySet()) {
            restoreBed(team);
            Location shop = spot(team, "shop");
            if (shop != null) {
                Villager v = shop.getWorld().spawn(shop, Villager.class, x -> {
                    x.setPersistent(false);
                    x.setAI(false);
                    x.setSilent(true);
                    x.setInvulnerable(true);
                    x.addScoreboardTag("zuyaevent");
                    x.addScoreboardTag("zuya-bwshop");
                    x.customName(mm("<gold><bold>SHOP"));
                    x.setCustomNameVisible(true);
                });
                spawned.add(v);
            }
        }
        for (Player p : list) {
            spawn(p);
            Data d = players.get(p.getUniqueId());
            title(p, "<bold>BED WARS", "Kamu tim " + d.team.nama());
        }
    }

    void stop() {
        running = false;
        countdown = -1;
        ending = -1;
        List<Player> list = online();
        players.clear();
        parties.clear();
        invites.clear();
        bridging.clear();
        heading.clear();
        for (Player p : list) {
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            plugin.restore(p);
        }
        clearArena();
    }

    private void clearArena() {
        spawned.forEach(e -> {
            e.getLocation().getChunk().load();
            e.remove();
        });
        spawned.clear();
        placed.forEach(l -> l.getBlock().setType(Material.AIR, false));
        placed.clear();
        for (Team team : Team.values()) restoreBed(team);
    }

    // Bed disimpan saat admin menandainya, supaya bisa dipasang lagi
    private void restoreBed(Team team) {
        String path = "bedwars.team." + team.name() + ".";
        for (String half : List.of("bed", "bed2")) {
            Location l = spot(team, half);
            String data = plugin.getConfig().getString(path + half + "-data");
            if (l != null && data != null) l.getBlock().setBlockData(Bukkit.createBlockData(data), false);
        }
    }

    // ---------- Pemain ----------

    private void spawn(Player p) {
        Data d = players.get(p.getUniqueId());
        d.respawn = 0;
        d.lastHit = null;
        plugin.clear(p);
        p.setFallDistance(0);
        p.setVelocity(new Vector());
        p.setFireTicks(0);
        p.teleport(spot(d.team, "spawn"));
        p.setGameMode(GameMode.SURVIVAL);
        p.getAttribute(Attribute.ATTACK_SPEED).setBaseValue(1024); // tanpa cooldown
        p.getInventory().addItem(sword(Material.WOODEN_SWORD, teams.get(d.team)));
        if (d.shears) p.getInventory().addItem(unbreakable(Material.SHEARS));
        if (d.pickaxe) p.getInventory().addItem(unbreakable(Material.IRON_PICKAXE));
        if (d.axe) p.getInventory().addItem(unbreakable(Material.IRON_AXE));
        dress(p);
        p.setNoDamageTicks(40);
    }

    private static ItemStack unbreakable(Material m) {
        ItemStack item = new ItemStack(m);
        item.editMeta(meta -> meta.setUnbreakable(true));
        return item;
    }

    // Pedang bisa klik kanan untuk menangkis, menahan separuh damage dari depan
    private ItemStack sword(Material m, TeamState state) {
        ItemStack item = unbreakable(m);
        if (state.sharp > 0) item.addEnchantment(Enchantment.SHARPNESS, state.sharp);
        item.setData(DataComponentTypes.BLOCKS_ATTACKS, BlocksAttacks.blocksAttacks()
            .blockDelaySeconds(0f)
            .disableCooldownScale(0f)
            .addDamageReduction(DamageReduction.damageReduction()
                .base(0f).factor(0.5f).horizontalBlockingAngle(90f).build())
            .build());
        return item;
    }

    private void dress(Player p) {
        p.getInventory().setArmorContents(armorOf(players.get(p.getUniqueId())));
    }

    private ItemStack[] armorOf(Data d) {
        TeamState state = teams.get(d.team);
        String[] sets = {"LEATHER", "CHAINMAIL", "IRON", "DIAMOND"};
        String[] parts = {"BOOTS", "LEGGINGS", "CHESTPLATE", "HELMET"};
        ItemStack[] armor = new ItemStack[4];
        for (int i = 0; i < 4; i++) {
            String set = i < 2 ? sets[d.armor] : "LEATHER";
            ItemStack item = unbreakable(Material.valueOf(set + "_" + parts[i]));
            if (set.equals("LEATHER")) item.editMeta(LeatherArmorMeta.class, m -> m.setColor(d.team.color));
            if (state.prot > 0) item.addEnchantment(Enchantment.PROTECTION, state.prot);
            armor[i] = item;
        }
        return armor;
    }

    private void die(Player p, Player killer) {
        Data d = players.get(p.getUniqueId());
        if (d == null || d.respawn > 0 || d.out) return;
        TeamState state = teams.get(d.team);
        if (killer == null && d.lastHit != null && System.currentTimeMillis() - d.lastHitAt < 10000) {
            killer = Bukkit.getPlayer(d.lastHit);
        }
        if (killer != null && playing(killer)) { // resource pindah ke pembunuh
            for (ItemStack item : p.getInventory().getContents()) {
                if (item != null && money(item.getType())) killer.getInventory().addItem(item);
            }
            killer.playSound(killer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        }
        // catat tampilan korban sebelum inventorinya dikosongkan
        ItemStack[] armor = Arrays.stream(p.getInventory().getArmorContents())
            .map(i -> i == null ? null : i.clone()).toArray(ItemStack[]::new);
        Location scene = p.getLocation().getY() < spot(d.team, "spawn").getY() - 20
            ? (d.ground != null ? d.ground : spot(d.team, "spawn")).clone() : p.getLocation();
        scene.setPitch(0);
        scene.setYaw(Math.round(scene.getYaw() / 90f) * 90f);
        all(d.team.nama() + " <gray>" + p.getName()
            + (killer != null ? " dibunuh " + killer.getName() : " mati")
            + (state.bed ? "" : " <aqua><bold>FINAL KILL!"));
        p.closeInventory();
        p.setItemOnCursor(null);
        p.getInventory().clear();
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
        p.setGameMode(GameMode.SPECTATOR);
        if (state.bed) {
            quickKill(scene, p, armor, d.team);
            p.teleport(spot(d.team, "spawn").clone().add(0, 8, 0));
            d.respawn = 5;
            title(p, "<red>KAMU MATI", "<gray>Respawn dalam 5 detik");
        } else {
            // yang gugur menonton animasinya dari depan atas
            Vector face = scene.getDirection().setY(0).normalize();
            Location seat = scene.clone().add(face.clone().multiply(6)).add(0, 4, 0);
            seat.setDirection(scene.clone().add(0, 1.5, 0).toVector().subtract(seat.toVector()));
            p.teleport(seat);
            finalKill(scene, p, armor, killer, d.team);
            d.out = true;
            title(p, "<red><bold>GUGUR", "<gray>Bed timmu sudah hancur");
            checkWin();
        }
    }

    private static boolean money(Material m) { return m == IRON || m == GOLD || m == DIAMOND || m == EMERALD; }

    private void checkWin() {
        if (!running || ending >= 0) return;
        Set<Team> left = EnumSet.noneOf(Team.class);
        players.forEach((id, d) -> {
            if (!d.out && Bukkit.getPlayer(id) != null) left.add(d.team);
        });
        if (left.size() > 1) return;
        Team winner = left.isEmpty() ? null : left.iterator().next();
        for (Player p : online()) {
            title(p, winner == null ? "<gray>SERI" : winner.nama() + " <gold>MENANG!", "");
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        }
        if (winner != null) {
            Bukkit.broadcast(mm("<gold>Tim " + winner.nama() + " <gold>memenangkan Bed Wars!"));
        }
        ending = 17;
        if (winner != null) { // tunggu animasi final kill selesai dulu
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (running && ending >= 0) victory(winner);
            }, 110L);
        }
    }

    // ---------- Jalan tiap detik ----------

    private void second() {
        // keluar lewat /event keluar atau cara lain: data sesinya sudah tidak ada
        players.keySet().removeIf(id -> {
            Player p = Bukkit.getPlayer(id);
            return p != null && !plugin.hasSession(p);
        });
        if (countdown >= 0) {
            if (countdown == 0) {
                countdown = -1;
                if (players.size() >= 2) begin();
                else all("<red>Pemain kurang.");
            } else {
                for (Player p : online()) title(p, "<yellow><bold>" + countdown, "");
                countdown--;
            }
        }
        if (!running) return;
        if (ending >= 0) {
            if (ending-- == 0) stop();
            return;
        }
        seconds++;
        checkWin();
        for (Team team : teams.keySet()) {
            Location gen = spot(team, "gen");
            if (gen == null) gen = spot(team, "spawn");
            int forge = teams.get(team).forge;
            drop(gen, IRON, 1 + forge / 2, 48);
            if (seconds % (6 - forge * 2) == 0) drop(gen, GOLD, 1, 12);
        }
        for (int i = 1; i <= 8; i++) {
            Location diamond = spot("diamond." + i), emerald = spot("emerald." + i);
            if (diamond != null && seconds % 30 == 0) drop(diamond, DIAMOND, 1, 4);
            if (emerald != null && seconds % 60 == 0) drop(emerald, EMERALD, 1, 2);
        }
        for (Player p : online()) {
            Data d = players.get(p.getUniqueId());
            if (d.respawn > 0) {
                if (--d.respawn == 0) spawn(p);
                else title(p, "<red>" + d.respawn, "<gray>menunggu respawn");
            } else if (!d.out) {
                if (teams.get(d.team).haste > 0) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 60, 0, true, false));
                }
                p.setFoodLevel(20);
            }
            String beds = teams.entrySet().stream()
                .map(e -> e.getKey().nama() + (e.getValue().bed ? " <green>✔" : " <red>✘"))
                .reduce((a, b) -> a + "  " + b).orElse("");
            p.sendActionBar(mm(beds));
        }
    }

    private void drop(Location at, Material m, int amount, int limit) {
        int there = 0;
        for (Entity e : at.getWorld().getNearbyEntities(at, 2, 2, 2)) {
            if (e instanceof Item item && item.getItemStack().getType() == m) there += item.getItemStack().getAmount();
        }
        if (there >= limit) return;
        Item item = at.getWorld().dropItem(at.clone().add(0, 0.5, 0), new ItemStack(m, amount));
        item.setVelocity(new Vector());
        spawned.add(item);
        spawned.removeIf(e -> e instanceof Item && !e.isValid());
    }

    // Jatuh ke void
    private void watch() {
        if (!running || ending >= 0) return;
        double lowest = teams.keySet().stream().mapToDouble(t -> spot(t, "spawn").getY()).min().orElse(0) - 30;
        for (Player p : online()) {
            Data d = players.get(p.getUniqueId());
            if (d == null || d.respawn > 0 || d.out) continue;
            if (p.getLocation().getY() < lowest) die(p, null);
            else if (p.getLocation().clone().subtract(0, 0.5, 0).getBlock().getType().isSolid()) d.ground = p.getLocation();
        }
    }

    // ---------- Shop ----------

    private void openShop(Player p) {
        Shop shop = new Shop();
        shop.inventory = Bukkit.createInventory(shop, 45, mm("<dark_gray>Shop Bed Wars"));
        for (Offer o : OFFERS) {
            ItemStack icon = new ItemStack(o.icon(), o.amount());
            icon.editMeta(m -> {
                m.displayName(Component.text(o.name()).decoration(TextDecoration.ITALIC, false));
                String money = o.money() == IRON ? "<white>Iron" : o.money() == GOLD ? "<gold>Gold"
                    : o.money() == DIAMOND ? "<aqua>Diamond" : "<green>Emerald";
                m.lore(List.of(mm("<!italic><gray>Harga: " + price(p, o) + " " + money)));
            });
            shop.inventory.setItem(o.slot(), icon);
        }
        p.openInventory(shop.inventory);
    }

    // Upgrade tim makin mahal tiap tingkat
    private int price(Player p, Offer o) {
        if (!o.key().startsWith("up-")) return o.price();
        TeamState s = teams.get(players.get(p.getUniqueId()).team);
        int level = switch (o.key()) {
            case "up-prot" -> s.prot;
            case "up-forge" -> s.forge;
            default -> 0;
        };
        return o.price() << level;
    }

    private void buy(Player p, Offer o) {
        Data d = players.get(p.getUniqueId());
        TeamState s = teams.get(d.team);
        boolean owned = switch (o.key()) {
            case "armor1" -> d.armor >= 1;
            case "armor2" -> d.armor >= 2;
            case "armor3" -> d.armor >= 3;
            case "shears" -> d.shears;
            case "pickaxe" -> d.pickaxe;
            case "axe" -> d.axe;
            case "up-sharp" -> s.sharp >= 1;
            case "up-prot" -> s.prot >= 3;
            case "up-forge" -> s.forge >= 2;
            case "up-haste" -> s.haste >= 1;
            default -> false;
        };
        int price = price(p, o);
        if (owned || !p.getInventory().containsAtLeast(new ItemStack(o.money()), price)) {
            p.sendMessage(mm(owned ? "<red>Sudah punya." : "<red>Uang belum cukup."));
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return;
        }
        p.getInventory().removeItem(new ItemStack(o.money(), price));
        switch (o.key()) {
            case "wool" -> p.getInventory().addItem(new ItemStack(d.team.wool, o.amount()));
            case "sword" -> {
                for (ItemStack item : p.getInventory().getStorageContents()) {
                    if (item != null && item.getType().name().endsWith("_SWORD")) p.getInventory().removeItem(item);
                }
                p.getInventory().addItem(sword(o.icon(), s));
            }
            case "stick" -> {
                ItemStack stick = new ItemStack(Material.STICK);
                stick.addUnsafeEnchantment(Enchantment.KNOCKBACK, 1);
                p.getInventory().addItem(stick);
            }
            case "armor1", "armor2", "armor3" -> {
                d.armor = o.key().charAt(5) - '0';
                dress(p);
            }
            case "shears" -> {
                d.shears = true;
                p.getInventory().addItem(unbreakable(Material.SHEARS));
            }
            case "pickaxe" -> {
                d.pickaxe = true;
                p.getInventory().addItem(unbreakable(Material.IRON_PICKAXE));
            }
            case "axe" -> {
                d.axe = true;
                p.getInventory().addItem(unbreakable(Material.IRON_AXE));
            }
            case "up-sharp" -> {
                s.sharp = 1;
                upgradeTeam(d.team, "Sharpness");
            }
            case "up-prot" -> {
                s.prot++;
                upgradeTeam(d.team, "Protection");
            }
            case "up-forge" -> {
                s.forge++;
                upgradeTeam(d.team, "Forge");
            }
            case "up-haste" -> {
                s.haste = 1;
                upgradeTeam(d.team, "Haste");
            }
            case "potion-speed" -> p.getInventory().addItem(potion(o.name(), PotionEffectType.SPEED, 45, 1));
            case "potion-jump" -> p.getInventory().addItem(potion(o.name(), PotionEffectType.JUMP_BOOST, 45, 4));
            case "potion-invis" -> p.getInventory().addItem(potion(o.name(), PotionEffectType.INVISIBILITY, 30, 0));
            default -> p.getInventory().addItem(new ItemStack(o.icon(), o.amount()));
        }
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_YES, 1f, 1f);
        openShop(p);
    }

    private static ItemStack potion(String name, PotionEffectType type, int seconds, int level) {
        ItemStack item = new ItemStack(Material.POTION);
        item.editMeta(PotionMeta.class, m -> {
            m.addCustomEffect(new PotionEffect(type, seconds * 20, level), true);
            m.displayName(Component.text(name).decoration(TextDecoration.ITALIC, false));
        });
        return item;
    }

    private void upgradeTeam(Team team, String name) {
        for (Player p : online()) {
            Data d = players.get(p.getUniqueId());
            if (d.team != team || d.out) continue;
            p.sendMessage(mm("<green>Tim membeli upgrade " + name));
            if (d.respawn > 0) continue;
            dress(p);
            for (ItemStack item : p.getInventory().getStorageContents()) {
                if (item != null && item.getType().name().endsWith("_SWORD") && teams.get(team).sharp > 0) {
                    item.addEnchantment(Enchantment.SHARPNESS, 1);
                }
            }
        }
    }

    @EventHandler
    public void onShop(PlayerInteractEntityEvent e) {
        if (!e.getRightClicked().getScoreboardTags().contains("zuya-bwshop")) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        Data d = players.get(p.getUniqueId());
        if (running && d != null && d.respawn == 0 && !d.out) {
            plugin.getServer().getScheduler().runTask(plugin, () -> openShop(p));
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !playing(p)) return;
        if (e.getView().getTopInventory().getHolder() instanceof Shop) {
            e.setCancelled(true);
            if (!running || e.getClickedInventory() != e.getView().getTopInventory()) return;
            for (Offer o : OFFERS) {
                if (o.slot() == e.getSlot()) {
                    buy(p, o);
                    return;
                }
            }
        } else if (e.getSlotType() == InventoryType.SlotType.ARMOR) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Shop) e.setCancelled(true);
    }

    // ---------- Pertarungan ----------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Data d = players.get(p.getUniqueId());
        if (d == null) return;
        if (!running || ending >= 0 || d.respawn > 0 || d.out) {
            e.setCancelled(true);
            return;
        }
        Player attacker = e.getDamageSource().getCausingEntity() instanceof Player a && a != p ? a : null;
        if (attacker != null) {
            Data from = players.get(attacker.getUniqueId());
            if (from == null || from.team == d.team
                    || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
                e.setCancelled(true);
                return;
            }
            if (e.getDamageSource().getDirectEntity() == attacker
                    && attacker.getInventory().getItemInMainHand().getType().name().endsWith("_AXE")) {
                e.setDamage(Math.min(e.getDamage(), 3));
            }
            // Bedrock: tangkis dengan jongkok sambil memegang pedang
            if (p.getUniqueId().getMostSignificantBits() == 0 && p.isSneaking() && !p.isBlocking()
                    && p.getInventory().getItemInMainHand().getType().name().endsWith("_SWORD")
                    && attacker.getLocation().toVector().subtract(p.getLocation().toVector())
                        .dot(p.getLocation().getDirection()) > 0) {
                e.setDamage(e.getDamage() * 0.5);
            }
            d.lastHit = attacker.getUniqueId();
            d.lastHitAt = System.currentTimeMillis();
        }
        if (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                || e.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
            e.setDamage(e.getDamage() * 0.35);
        }
        if (e.getFinalDamage() >= p.getHealth()) { // tidak benar-benar mati: tanpa layar kematian
            e.setCancelled(true);
            die(p, attacker);
        } else if (attacker != null && e.getDamageSource().getDirectEntity() == attacker) {
            knockback(attacker, p);
        }
    }

    // Knockback gaya 1.8
    private void knockback(Player attacker, Player victim) {
        Vector push = victim.getLocation().toVector().subtract(attacker.getLocation().toVector()).setY(0);
        if (push.lengthSquared() < 0.001) return;
        double power = (attacker.isSprinting() ? 0.65 : 0.42)
            + attacker.getInventory().getItemInMainHand().getEnchantmentLevel(Enchantment.KNOCKBACK) * 0.5;
        Vector velocity = push.normalize().multiply(power).setY(0.36);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (playing(victim) && victim.getGameMode() == GameMode.SURVIVAL) victim.setVelocity(velocity);
        });
    }

    @EventHandler
    public void onRealDeath(PlayerDeathEvent e) {
        if (!playing(e.getEntity())) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
    }

    // ---------- Block dan arena ----------

    private boolean protectedArea(Location at) {
        for (Team team : teams.keySet()) {
            for (String key : List.of("spawn", "gen", "shop")) {
                Location l = spot(team, key);
                if (l != null && l.getWorld().equals(at.getWorld()) && l.distanceSquared(at) < 6) return true;
            }
        }
        for (int i = 1; i <= 8; i++) {
            for (String key : List.of("diamond." + i, "emerald." + i)) {
                Location l = spot(key);
                if (l != null && l.getWorld().equals(at.getWorld()) && l.distanceSquared(at) < 6) return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!playing(e.getPlayer())) return;
        Block block = e.getBlockPlaced();
        if (!running || protectedArea(block.getLocation().add(0.5, 0, 0.5))) {
            e.setCancelled(true);
        } else if (block.getType() == Material.TNT) { // langsung menyala
            e.setCancelled(true);
            e.getPlayer().getInventory().removeItem(new ItemStack(Material.TNT, 1));
            TNTPrimed tnt = block.getWorld().spawn(block.getLocation().add(0.5, 0, 0.5), TNTPrimed.class);
            tnt.setSource(e.getPlayer());
            tnt.setFuseTicks(50);
            spawned.add(tnt);
        } else {
            placed.add(block.getLocation());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (!playing(p)) return;
        Location at = e.getBlock().getLocation();
        if (!running) {
            e.setCancelled(true);
            return;
        }
        for (Team team : teams.keySet()) {
            Location a = spot(team, "bed"), b = spot(team, "bed2");
            boolean isBed = (a != null && at.equals(a.getBlock().getLocation()))
                || (b != null && at.equals(b.getBlock().getLocation()));
            if (!isBed) continue;
            e.setCancelled(true);
            if (players.get(p.getUniqueId()).team == team) {
                p.sendMessage(mm("<red>Itu bed timmu sendiri."));
            } else if (teams.get(team).bed) {
                teams.get(team).bed = false;
                if (a != null) a.getBlock().setType(Material.AIR, false);
                if (b != null) b.getBlock().setType(Material.AIR, false);
                all("<bold>BED " + team.nama() + "</bold> <gray>dihancurkan oleh " + p.getName() + "!");
                bedAnimation(p, a != null ? a : at, team);
                for (Player other : online()) {
                    other.playSound(other.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7f, 1f);
                    if (players.get(other.getUniqueId()).team == team) {
                        title(other, "<red><bold>BED HANCUR", "<gray>Kamu tidak bisa respawn lagi");
                    }
                }
            }
            return;
        }
        if (!placed.remove(at)) {
            e.setCancelled(true);
            p.sendMessage(mm("<red>Hanya block pasangan pemain yang bisa dipecah."));
        }
    }

    private Mannequin puppet(Location at, Player member, ItemStack[] armor, ItemStack hand) {
        Mannequin model = at.getWorld().spawn(at, Mannequin.class, m -> {
            m.setPersistent(false);
            m.addScoreboardTag("zuyaevent");
            m.setInvulnerable(true);
            m.setGravity(false);
            m.setImmovable(true);
            m.setDescription(null);
            m.setProfile(ResolvableProfile.resolvableProfile(member.getPlayerProfile()));
            m.getEquipment().setArmorContents(armor);
            if (hand != null) m.getEquipment().setItemInMainHand(hand);
        });
        spawned.add(model);
        return model;
    }

    private BlockDisplay piece(Location at, Material material, float sx, float sy, float sz) {
        Location start = at.clone();
        start.setYaw(0);
        start.setPitch(0);
        BlockDisplay d = start.getWorld().spawn(start, BlockDisplay.class, b -> {
            b.setPersistent(false);
            b.setBlock(material.createBlockData());
            b.setTransformation(new Transformation(new Vector3f(-sx / 2, 0, -sz / 2), new Quaternionf(),
                new Vector3f(sx, sy, sz), new Quaternionf()));
            b.setTeleportDuration(3);
        });
        spawned.add(d);
        return d;
    }

    // Kill biasa: singkat, sekitar 1 detik
    private void quickKill(Location at, Player victim, ItemStack[] armor, Team team) {
        World w = at.getWorld();
        Mannequin body = puppet(at, victim, armor, null);
        Particle.DustOptions dust = new Particle.DustOptions(team.color, 1.3f);
        w.playSound(at, Sound.ENTITY_PLAYER_HURT, 1.5f, 1f);
        new BukkitRunnable() {
            int t;

            @Override
            public void run() {
                if (!body.isValid() || t >= 22) {
                    if (body.isValid()) {
                        w.spawnParticle(Particle.CLOUD, at.clone().add(0, 0.4, 0), 12, 0.3, 0.2, 0.3, 0.03);
                        w.spawnParticle(Particle.DUST, at.clone().add(0, 0.6, 0), 15, 0.4, 0.4, 0.4, 0, dust);
                        w.playSound(at, Sound.ENTITY_ITEM_PICKUP, 1.5f, 0.6f);
                    }
                    body.remove();
                    cancel();
                    return;
                }
                if (t == 2) body.playHurtAnimation(0);
                if (t == 6) body.setPose(Pose.SLEEPING, true);
                t++;
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    // Final kill: bed warna tim tersusun, korban ditidurkan, lalu diluncurkan jadi kembang api
    private void finalKill(Location base, Player victim, ItemStack[] armor, Player killer, Team team) {
        World w = base.getWorld();
        Vector front = base.getDirection().setY(0).normalize();
        Vector side = new Vector(-front.getZ(), 0, front.getX());
        Mannequin body = puppet(base, victim, armor, null);
        body.customName(mm("<red><bold>☠ " + victim.getName()));
        body.setCustomNameVisible(true);
        Location from = base.clone().add(side.clone().multiply(3));
        from.setDirection(side.clone().multiply(-1));
        Mannequin hero = killer == null ? null : puppet(from, killer, killer.getInventory().getArmorContents(),
            killer.getInventory().getItemInMainHand().clone());

        List<BlockDisplay> bed = new ArrayList<>();
        List<Location> spots = new ArrayList<>();
        for (int i = 0; i < 6; i++) { // 2 lebar x 3 panjang
            Location spot = base.clone().add(front.clone().multiply((i / 2 - 1) * 0.65))
                .add(side.clone().multiply((i % 2 - 0.5) * 0.65));
            spots.add(spot);
            double angle = i * Math.PI / 3;
            bed.add(piece(base.clone().add(Math.cos(angle) * 4, 3, Math.sin(angle) * 4),
                i < 2 ? Material.WHITE_WOOL : team.wool, 0.65f, 0.3f, 0.65f));
        }
        Particle.DustOptions dust = new Particle.DustOptions(team.color, 1.5f);
        w.playSound(base, Sound.BLOCK_BELL_RESONATE, 2f, 0.7f);

        new BukkitRunnable() {
            int t;

            @Override
            public void run() {
                if (!body.isValid() || t >= 104) {
                    body.remove();
                    if (hero != null) hero.remove();
                    bed.forEach(Entity::remove);
                    cancel();
                    return;
                }
                // balok wool terbang menyusun bed
                if (t >= 2 && t < 20 && (t - 2) % 3 == 0) {
                    int i = (t - 2) / 3;
                    if (i < bed.size()) {
                        bed.get(i).teleport(spots.get(i));
                        w.playSound(base, Sound.BLOCK_WOOL_PLACE, 2f, 0.8f + i * 0.1f);
                    }
                }
                if (t == 22) {
                    body.setPose(Pose.SLEEPING, true);
                    body.teleport(base.clone().add(0, 0.3, 0));
                }
                // pembunuh berjalan mendekat, menepuk, lalu memberi hormat
                if (hero != null && t >= 24 && t <= 44) {
                    Location step = from.clone().subtract(side.clone().multiply((t - 24) * 0.085));
                    hero.teleport(step);
                }
                if (hero != null && t == 47) hero.swingMainHand();
                if (hero != null && t == 53) hero.setPose(Pose.SNEAKING, true);
                if (t >= 30 && t < 58 && t % 6 == 0) {
                    w.spawnParticle(Particle.NOTE, base.clone().add(0, 1.4, 0), 2, 0.4, 0.2, 0.4, 1);
                    w.playSound(base, Sound.BLOCK_NOTE_BLOCK_BELL, 1.5f, 1.2f - (t - 30) * 0.015f);
                }
                // bed meluncur seperti roket
                if (t >= 60 && t < 84) {
                    if (t == 60) w.playSound(base, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 2f, 0.7f);
                    double rise = Math.pow((t - 60) / 24.0, 2) * 11;
                    body.teleport(base.clone().add(0, 0.3 + rise, 0));
                    for (int i = 0; i < bed.size(); i++) bed.get(i).teleport(spots.get(i).clone().add(0, rise, 0));
                    w.spawnParticle(Particle.FLAME, base.clone().add(0, rise - 0.3, 0), 8, 0.35, 0.1, 0.35, 0.02);
                    w.spawnParticle(Particle.DUST, base.clone().add(0, rise - 0.6, 0), 6, 0.3, 0.3, 0.3, 0, dust);
                }
                if (t == 84) {
                    Location sky = base.clone().add(0, 11.5, 0);
                    body.remove();
                    // body sudah hilang: bersihkan sisanya di sini supaya ledakannya tetap tampil
                    bed.forEach(Entity::remove);
                    w.spawnParticle(Particle.FIREWORK, sky, 70, 0.2, 0.2, 0.2, 0.25);
                    w.spawnParticle(Particle.DUST, sky, 60, 1.6, 1.6, 1.6, 0, dust);
                    w.strikeLightningEffect(base);
                    w.playSound(base, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 2f, 0.9f);
                    if (hero != null) {
                        spawned.remove(hero);
                        Mannequin leaving = hero;
                        plugin.getServer().getScheduler().runTaskLater(plugin, leaving::remove, 20L);
                    }
                    cancel();
                    return;
                }
                t++;
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    // Menang: tim berdiri di bed raksasa, yang gugur melayang di belakang
    private void victory(Team winner) {
        Location lobby = spot("lobby");
        if (lobby == null) return;
        World w = lobby.getWorld();
        double yaw = Math.toRadians(Math.round(lobby.getYaw() / 90f) * 90f);
        Vector front = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Vector side = new Vector(-front.getZ(), 0, front.getX());
        Location center = lobby.clone().add(front.clone().multiply(6));
        center.setDirection(front.clone().multiply(-1));

        Location seat = lobby.clone().add(0, 2.5, 0);
        seat.setDirection(center.clone().add(0, 1.5, 0).toVector().subtract(seat.toVector()));
        for (Player p : online()) {
            p.closeInventory();
            p.setGameMode(GameMode.SPECTATOR);
            p.teleport(seat);
            title(p, winner.nama() + " <gold><bold>MENANG!", "<yellow>Juara Bed Wars");
        }

        // bed raksasa: kasur warna tim, bantal putih, empat kaki
        boolean alongX = Math.abs(front.getX()) > 0.5;
        piece(center.clone().add(0, 0.4, 0), winner.wool, alongX ? 3f : 7f, 0.5f, alongX ? 7f : 3f);
        piece(center.clone().add(side.clone().multiply(2.9)).add(0, 0.9, 0), Material.WHITE_WOOL,
            alongX ? 2.6f : 1f, 0.25f, alongX ? 1f : 2.6f);
        for (int x = -1; x <= 1; x += 2) {
            for (int z = -1; z <= 1; z += 2) {
                piece(center.clone().add(side.clone().multiply(x * 3.2)).add(front.clone().multiply(z * 1.2)),
                    Material.OAK_PLANKS, 0.5f, 0.4f, 0.5f);
            }
        }

        List<Mannequin> models = new ArrayList<>();
        List<Location> spots = new ArrayList<>();
        List<Boolean> fallen = new ArrayList<>();
        int alive = 0, dead = 0;
        for (Player p : online()) {
            Data d = players.get(p.getUniqueId());
            if (d.team != winner) continue;
            int order = d.out ? dead++ : alive++;
            double offset = ((order + 1) / 2) * 1.4 * (order % 2 == 0 ? -1 : 1);
            Location at = center.clone().add(side.clone().multiply(offset))
                .add(0, d.out ? 2.4 : 0.9, 0)
                .add(front.clone().multiply(d.out ? 1.5 : 0));
            ItemStack hand = d.out ? null : new ItemStack(Material.DIAMOND_SWORD);
            Mannequin model = puppet(at, p, armorOf(d), hand);
            model.customName(mm(d.out ? "<gray>☠ " + p.getName() : "<gold><bold>" + p.getName()));
            model.setCustomNameVisible(true);
            models.add(model);
            spots.add(at);
            fallen.add(d.out);
        }

        Particle.DustOptions dust = new Particle.DustOptions(winner.color, 1.6f);
        w.strikeLightningEffect(center.clone().add(side.clone().multiply(5)));
        w.strikeLightningEffect(center.clone().subtract(side.clone().multiply(5)));

        new BukkitRunnable() {
            int t;

            @Override
            public void run() {
                if (!running || t >= 200) {
                    cancel();
                    return;
                }
                for (int i = 0; i < models.size(); i++) {
                    Mannequin model = models.get(i);
                    if (!model.isValid()) continue;
                    if (fallen.get(i)) { // melayang naik turun
                        model.teleport(spots.get(i).clone().add(0, Math.sin(t / 10.0 + i) * 0.25, 0));
                        if (t % 6 == 0) w.spawnParticle(Particle.END_ROD, model.getLocation(), 2, 0.25, 0.1, 0.25, 0.01);
                    } else if (t % 20 == (i * 5) % 20) {
                        model.swingMainHand();
                    } else if (i > 0 && t % 40 == 30) {
                        model.setPose(model.getPose() == Pose.SNEAKING ? Pose.STANDING : Pose.SNEAKING, true);
                    }
                }
                if (t % 14 == 0) { // kembang api di atas belakang
                    ThreadLocalRandom r = ThreadLocalRandom.current();
                    Location sky = center.clone().add(side.clone().multiply(r.nextDouble(-6, 6)))
                        .add(front.clone().multiply(3)).add(0, r.nextDouble(5, 8), 0);
                    w.spawnParticle(Particle.FIREWORK, sky, 35, 0.1, 0.1, 0.1, 0.18);
                    w.spawnParticle(Particle.DUST, sky, 25, 1.2, 1.2, 1.2, 0, dust);
                    w.playSound(sky, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 2f, r.nextFloat(0.8f, 1.2f));
                }
                if (t % 5 == 0) { // Bedrock tidak melihat block display
                    for (Player p : w.getNearbyPlayers(center, 32)) {
                        if (p.getUniqueId().getMostSignificantBits() != 0) continue;
                        p.spawnParticle(Particle.BLOCK, center.clone().add(0, 0.8, 0), 12,
                            alongX ? 0.8 : 1.8, 0.05, alongX ? 1.8 : 0.8, 0, winner.wool.createBlockData());
                    }
                }
                t++;
            }
        }.runTaskTimer(plugin, 1L, 1L);
        w.playSound(center, Sound.UI_TOAST_CHALLENGE_COMPLETE, 2f, 1f);
    }

    // Mannequin berarmor menghantam bed, serpihannya terangkat lalu pecah (hanya tampilan)
    private void bedAnimation(Player breaker, Location bed, Team team) {
        World w = bed.getWorld();
        Location center = bed.getBlock().getLocation().add(0.5, 0, 0.5);
        Vector from = breaker.getLocation().toVector().subtract(center.toVector()).setY(0);
        if (from.lengthSquared() < 0.01) from = new Vector(1, 0, 0);
        from.normalize();
        Location stand = center.clone().add(from.clone().multiply(1.4));
        stand.setDirection(from.clone().multiply(-1));

        Mannequin model = w.spawn(stand, Mannequin.class, m -> {
            m.setPersistent(false);
            m.addScoreboardTag("zuyaevent");
            m.setInvulnerable(true);
            m.setGravity(false);
            m.setImmovable(true);
            m.setDescription(null);
            m.setProfile(ResolvableProfile.resolvableProfile(breaker.getPlayerProfile()));
            m.getEquipment().setArmorContents(breaker.getInventory().getArmorContents());
            m.getEquipment().setItemInMainHand(new ItemStack(Material.DIAMOND_AXE));
        });
        spawned.add(model);

        List<BlockDisplay> pieces = new ArrayList<>();
        Material[] look = {team.wool, team.wool, Material.WHITE_WOOL, Material.OAK_PLANKS, team.wool, Material.OAK_PLANKS};
        for (Material material : look) {
            BlockDisplay d = w.spawn(center, BlockDisplay.class, b -> {
                b.setPersistent(false);
                b.setBlock(material.createBlockData());
                b.setTransformation(new Transformation(new Vector3f(-0.22f, 0, -0.22f), new Quaternionf(),
                    new Vector3f(0.45f), new Quaternionf()));
                b.setTeleportDuration(3);
            });
            pieces.add(d);
            spawned.add(d);
        }
        Particle.DustOptions dust = new Particle.DustOptions(team.color, 1.4f);

        new BukkitRunnable() {
            int t;

            @Override
            public void run() {
                if (!model.isValid() || t >= 60) {
                    model.remove();
                    pieces.forEach(Entity::remove);
                    cancel();
                    return;
                }
                if (t == 6 || t == 14) {
                    model.swingMainHand();
                    w.spawnParticle(Particle.BLOCK, center.clone().add(0, 0.4, 0), 25, 0.4, 0.2, 0.4, 0.2,
                        team.wool.createBlockData());
                    w.playSound(center, Sound.BLOCK_WOOD_BREAK, 2f, 0.6f);
                }
                if (t >= 16 && t < 36) { // serpihan terangkat dan berputar
                    double rise = (t - 16) / 20.0;
                    for (int i = 0; i < pieces.size(); i++) {
                        double angle = t * 0.25 + i * Math.PI / 3;
                        Location to = center.clone().add(Math.cos(angle) * 0.9, 0.3 + rise * 1.6, Math.sin(angle) * 0.9);
                        to.setYaw(0);
                        to.setPitch(0);
                        pieces.get(i).teleport(to);
                    }
                    w.spawnParticle(Particle.DUST, center.clone().add(0, 0.3 + rise * 1.6, 0), 4, 0.7, 0.2, 0.7, 0, dust);
                }
                if (t == 36) {
                    pieces.forEach(Entity::remove);
                    w.strikeLightningEffect(center);
                    w.spawnParticle(Particle.FIREWORK, center.clone().add(0, 1.8, 0), 40, 0.2, 0.2, 0.2, 0.18);
                    w.spawnParticle(Particle.DUST, center.clone().add(0, 1.8, 0), 40, 0.8, 0.8, 0.8, 0, dust);
                    w.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 2f, 1.2f);
                }
                if (t == 42) model.setPose(Pose.SNEAKING, true);
                t++;
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    // Ledakan hanya menghancurkan block pasangan pemain
    @EventHandler(priority = EventPriority.HIGH)
    public void onExplode(EntityExplodeEvent e) {
        if (!running || !isArena(e.getEntity().getWorld())) return;
        e.blockList().removeIf(b -> b.getType() == Material.OBSIDIAN || b.getType() == Material.GLASS || !placed.contains(b.getLocation()));
        e.blockList().forEach(b -> placed.remove(b.getLocation()));
        e.setYield(0);
    }

    @EventHandler
    public void onFireball(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        ItemStack item = e.getItem();
        if (!playing(p) || !running || item == null || item.getType() != Material.FIRE_CHARGE
                || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
        e.setCancelled(true);
        if (p.hasCooldown(Material.FIRE_CHARGE)) return;
        p.setCooldown(Material.FIRE_CHARGE, 10);
        item.setAmount(item.getAmount() - 1);
        Fireball ball = p.launchProjectile(Fireball.class, p.getLocation().getDirection().multiply(1.2));
        ball.setYield(2f);
        ball.setIsIncendiary(false);
        spawned.add(ball);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (!playing(e.getPlayer())) return;
        Material m = e.getItemDrop().getItemStack().getType();
        if (!money(m) && !m.isBlock()) e.setCancelled(true);
        else spawned.add(e.getItemDrop());
    }

    @EventHandler(ignoreCancelled = true)
    public void onCraft(CraftItemEvent e) {
        if (e.getWhoClicked() instanceof Player p && playing(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onHunger(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player p && playing(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onBedSleep(PlayerBedEnterEvent e) {
        if (playing(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        // barang survival dikembalikan ZuyaEvent saat pemain masuk lagi
        dropParty(e.getPlayer().getUniqueId());
        if (players.remove(e.getPlayer().getUniqueId()) != null && running) {
            plugin.getServer().getScheduler().runTask(plugin, this::checkWin);
        }
    }

    // ---------- Command ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        String sub = args.length == 0 ? "menu" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("menu")) playerMenu(p);
        else if (sub.equals("join")) join(p);
        else if (sub.equals("leave") || sub.equals("keluar")) leave(p);
        else if (sub.equals("accept")) answer(p, true);
        else if (sub.equals("decline")) answer(p, false);
        else if (sub.equals("invite")) {
            if (args.length > 1) invite(p, Bukkit.getPlayerExact(args[1]));
            else inviteMenu(p);
        }
        else if (!p.hasPermission("zuyaevent.admin")) p.sendMessage(mm("<red>/bedwars join atau /bedwars leave"));
        else if (sub.equals("start")) start(p);
        else if (sub.equals("stop")) stop();
        else if (sub.equals("status")) {
            p.sendMessage(mm("<gray>Lobby: " + (spot("lobby") != null) + ", tim siap: " + readyTeams()
                + ", pemain: " + players.size()));
        } else if (sub.equals("set") && args.length > 1 && !running) set(p, args);
        else p.sendMessage(mm("<yellow>/bedwars set lobby|diamond|emerald, set spawn|bed|shop|gen <tim>, start, stop, status"));
        return true;
    }

    private void set(Player p, String[] args) {
        String what = args[1].toLowerCase(Locale.ROOT);
        var config = plugin.getConfig();
        if (what.equals("lobby")) {
            config.set("bedwars.lobby", p.getLocation());
        } else if (what.equals("diamond") || what.equals("emerald")) {
            int i = 1;
            while (i < 8 && config.getLocation("bedwars." + what + "." + i) != null) i++;
            config.set("bedwars." + what + "." + i, p.getLocation());
        } else {
            Team team = null;
            for (Team t : Team.values()) {
                if (args.length > 2 && t.name().equalsIgnoreCase(args[2])) team = t;
            }
            if (team == null || !List.of("spawn", "bed", "shop", "gen").contains(what)) {
                p.sendMessage(mm("<red>Tim: merah, biru, hijau, kuning, aqua, pink, abu, putih"));
                return;
            }
            String path = "bedwars.team." + team.name() + ".";
            if (what.equals("bed")) {
                Block block = p.getTargetBlockExact(5);
                if (block == null || !(block.getBlockData() instanceof Bed bed)) {
                    p.sendMessage(mm("<red>Lihat ke bed dari dekat."));
                    return;
                }
                Block other = block.getRelative(bed.getPart() == Bed.Part.FOOT
                    ? bed.getFacing() : bed.getFacing().getOppositeFace());
                config.set(path + "bed", block.getLocation());
                config.set(path + "bed-data", bed.getAsString());
                config.set(path + "bed2", other.getLocation());
                config.set(path + "bed2-data", other.getBlockData().getAsString());
            } else {
                config.set(path + what, p.getLocation());
            }
        }
        plugin.saveConfig();
        p.sendMessage(mm("<green>Tersimpan."));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = args.length == 1 ? List.of("join", "leave", "invite", "accept", "decline", "set", "start", "stop", "status")
            : args.length == 2 && args[0].equals("set")
                ? List.of("lobby", "spawn", "bed", "shop", "gen", "diamond", "emerald")
            : args.length == 3
            ? Arrays.stream(Team.values()).map(t -> t.name().toLowerCase(Locale.ROOT)).toList() : List.of();
        if (args.length == 2 && args[0].equals("invite")) options = Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
        return options.stream().filter(o -> o.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))).toList();
    }
}
