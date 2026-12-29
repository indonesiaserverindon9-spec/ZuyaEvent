package id.zuya.event;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.*;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class ZuyaEvent extends JavaPlugin implements Listener {
    private static final String BLACKLIST = "home,homes,zhome,sethome,back,spawn,warp,rtp,tpa,tpaccept,tpahere,ec,enderchest,bp,backpack,ah,trade,pay,shop,sell,kit,mv,mvtp";
    private final Set<UUID> registered = new HashSet<>();
    private final Set<UUID> alive = new HashSet<>();
    private final Set<UUID> spectators = new HashSet<>();
    private final Set<UUID> restoring = new HashSet<>();
    private File sessionFile;
    private YamlConfiguration sessions;
    private BukkitTask endTask;
    private boolean running;
    private int elapsed;
    private int total;
    private World world;
    private Location oldCenter;
    private double oldSize;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sessionFile = new File(getDataFolder(), "sessions.yml");
        sessions = YamlConfiguration.loadConfiguration(sessionFile);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    @Override
    public void onDisable() {
        stop();
        for (Player p : Bukkit.getOnlinePlayers()) restore(p);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (cmd.getName().equals("event")) memberMenu(p);
        else adminMenu(p);
        return true;
    }

    // ---------- Menu ----------

    private void memberMenu(Player p) {
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button(on("open-uhc") ? "<green>⚔ Speed UHC (Gabung)" : "<gray>🔒 Speed UHC (Tutup)", (v, a) -> join(p, "uhc")));
        buttons.add(button(on("open-purge") ? "<red>☠ The Purge (Gabung)" : "<gray>🔒 The Purge (Tutup)", (v, a) -> join(p, "purge")));
        if (hasSession(p)) {
            buttons.add(button("<yellow>⏏ Keluar event", (v, a) -> {
                registered.remove(p.getUniqueId());
                eliminate(p);
                restore(p);
            }));
        }
        menu(p, "<gradient:#00e5ff:#b388ff><bold>EVENT ZUYA", buttons, 1);
    }

    private void adminMenu(Player p) {
        if (!admin(p)) return;
        boolean spread = getConfig().getBoolean("spread", true);
        menu(p, "<gradient:#00e5ff:#b388ff><bold>ADMIN EVENT", List.of(
            button(running ? "<red>■ Stop Speed UHC" : "<green>▶ Mulai Speed UHC", (v, a) -> {
                if (running) stop(); else start(p);
            }),
            button("<yellow>⚙ Pengaturan UHC", (v, a) -> settings(p)),
            button(spread ? "<green>⇄ Mode: Sebar" : "<aqua>◎ Mode: Satu titik", (v, a) -> {
                set("spread", !spread);
                adminMenu(p);
            }),
            button("<light_purple>🛡 Proteksi & command", (v, a) -> protectionMenu(p)),
            toggle(p, "open-uhc", "Speed UHC", () -> adminMenu(p)),
            arenaButton(p, "uhc", "Speed UHC"),
            toggle(p, "open-purge", "The Purge", () -> adminMenu(p)),
            arenaButton(p, "purge", "The Purge"),
            button("<yellow>⏏ Pulangkan semua", (v, a) -> {
                stop();
                registered.clear();
                for (Player other : Bukkit.getOnlinePlayers()) restore(other);
                adminMenu(p);
            })
        ), 2);
    }

    private void protectionMenu(Player p) {
        menu(p, "<light_purple><bold>PROTEKSI ARENA", List.of(
            toggle(p, "allow-hit", "Pukul player", () -> protectionMenu(p)),
            toggle(p, "allow-break", "Hancurkan block", () -> protectionMenu(p)),
            toggle(p, "allow-place", "Taruh block", () -> protectionMenu(p)),
            toggle(p, "allow-use", "Pakai block", () -> protectionMenu(p)),
            button("<red>⌨ Blacklist command", (v, a) -> blacklistMenu(p)),
            button("<gray>← Kembali", (v, a) -> adminMenu(p))
        ), 2);
    }

    private void blacklistMenu(Player p) {
        DialogBase base = DialogBase.builder(mm("<red><bold>Blacklist Command"))
            .inputs(List.of(DialogInput.text("list", mm("Tanpa /, pisahkan dengan koma"))
                .initial(getConfig().getString("blacklist", BLACKLIST)).maxLength(1000).build()))
            .build();
        show(p, base, DialogType.confirmation(
            button("<green>Simpan", (v, a) -> {
                String value = v.getText("list");
                if (value != null && admin(p)) set("blacklist", value.toLowerCase(Locale.ROOT));
                protectionMenu(p);
            }),
            button("<gray>Batal", (v, a) -> protectionMenu(p))));
    }

    private ActionButton toggle(Player p, String key, String name, Runnable back) {
        return button(name + (on(key) ? ": <green>ON" : ": <red>OFF"), (v, a) -> {
            if (!admin(p)) return;
            set(key, !on(key));
            back.run();
        });
    }

    private ActionButton arenaButton(Player p, String type, String name) {
        return button("<aqua>⌖ Set arena " + name, (v, a) -> {
            if (!admin(p)) return;
            if (mainWorld(p.getWorld())) {
                msg(p, "<red>Arena tidak boleh di world utama.");
            } else {
                set("arena-" + type, p.getLocation());
                msg(p, "<green>Arena " + name + " disimpan.");
            }
            adminMenu(p);
        });
    }

    private void settings(Player p) {
        String[][] fields = {
            {"uhc-title", "Judul scoreboard"}, {"pvp-minutes", "PvP on (menit)"},
            {"apple-chance", "Peluang apel (0-100)"}, {"tool-enchant", "Enchant tools (nama:level)"},
            {"sword-enchant", "Enchant sword (nama:level)"}, {"radius", "Radius awal border"},
            {"shrink-start", "Border mulai menyusut (menit ke)"},
            {"shrink-per-minute", "Susut radius per menit (blok)"}, {"min-radius", "Radius paling kecil"}};
        List<DialogInput> inputs = new ArrayList<>();
        for (String[] f : fields) {
            inputs.add(DialogInput.text(f[0].replace('-', '_'), mm(f[1]))
                .initial(text(f[0])).maxLength(100).build());
        }
        show(p, DialogBase.builder(mm("<yellow><bold>Pengaturan Speed UHC")).inputs(inputs).build(),
            DialogType.confirmation(
                button("<green>Simpan", (v, a) -> {
                    if (!admin(p)) return;
                    for (String[] f : fields) {
                        String value = v.getText(f[0].replace('-', '_'));
                        if (value != null && !value.isBlank()) set(f[0], value.trim());
                    }
                    adminMenu(p);
                }),
                button("<gray>Batal", (v, a) -> adminMenu(p))));
    }

    // ---------- Inventory disimpan dan dikembalikan ----------

    private boolean hasSession(Player p) {
        return sessions.isConfigurationSection(p.getUniqueId().toString());
    }

    private boolean saveSession(Player p) {
        p.closeInventory();
        String path = p.getUniqueId() + ".";
        sessions.set(path + "location", p.getLocation());
        sessions.set(path + "items", Arrays.asList(p.getInventory().getContents()));
        sessions.set(path + "level", p.getLevel());
        sessions.set(path + "exp", (double) p.getExp());
        sessions.set(path + "health", p.getHealth());
        sessions.set(path + "food", p.getFoodLevel());
        sessions.set(path + "mode", p.getGameMode().name());
        sessions.set(path + "effects", new ArrayList<>(p.getActivePotionEffects()));
        return saveSessions();
    }

    private boolean saveSessions() {
        try {
            sessions.save(sessionFile);
            return true;
        } catch (IOException e) {
            getLogger().severe("Gagal menyimpan sessions.yml: " + e.getMessage());
            return false;
        }
    }

    private void clear(Player p) {
        p.setItemOnCursor(null);
        p.getInventory().clear();
        p.setLevel(0);
        p.setExp(0);
        p.setFoodLevel(20);
        for (PotionEffect effect : p.getActivePotionEffects()) p.removePotionEffect(effect.getType());
        p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
    }

    private void restore(Player p) {
        if (!hasSession(p) || p.isDead()) return;
        UUID id = p.getUniqueId();
        String path = id + ".";
        Location back = sessions.getLocation(path + "location");
        if (back == null || !back.isWorldLoaded()) back = Bukkit.getWorlds().get(0).getSpawnLocation();

        spectators.remove(id);
        restoring.add(id);
        p.closeInventory();
        p.leaveVehicle();
        boolean moved = p.teleport(back);
        restoring.remove(id);
        if (!moved) {
            msg(p, "<red>Gagal pulang, buka /event lalu tekan Keluar.");
            return;
        }
        clear(p);
        List<?> items = sessions.getList(path + "items", List.of());
        p.getInventory().setContents(items.stream().map(o -> (ItemStack) o).toArray(ItemStack[]::new));
        p.setLevel(sessions.getInt(path + "level"));
        p.setExp((float) sessions.getDouble(path + "exp"));
        p.setFoodLevel(sessions.getInt(path + "food", 20));
        p.setGameMode(GameMode.valueOf(sessions.getString(path + "mode", "SURVIVAL")));
        for (Object o : sessions.getList(path + "effects", List.of())) {
            if (o instanceof PotionEffect effect) p.addPotionEffect(effect);
        }
        double max = p.getAttribute(Attribute.MAX_HEALTH).getValue();
        p.setHealth(Math.max(1, Math.min(max, sessions.getDouble(path + "health", max))));
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        p.saveData();
        sessions.set(id.toString(), null);
        saveSessions();
        msg(p, "<green>Barang survival kamu sudah dikembalikan.");
    }

    // ---------- Jalannya event ----------

    private void join(Player p, String type) {
        Location arena = getConfig().getLocation("arena-" + type);
        if (!on("open-" + type) || (running && type.equals("uhc"))) {
            msg(p, "<red>Event sedang ditutup.");
        } else if (arena == null || !arena.isWorldLoaded()) {
            msg(p, "<red>Arena belum diatur admin.");
        } else if (alive.contains(p.getUniqueId()) || p.isDead()) {
            msg(p, "<red>Kamu sedang dalam event.");
        } else {
            boolean fresh = !hasSession(p);
            if (fresh && !saveSession(p)) {
                msg(p, "<red>Inventory gagal disimpan, batal gabung.");
                return;
            }
            p.leaveVehicle();
            if (!p.teleport(arena)) {
                if (fresh) {
                    sessions.set(p.getUniqueId().toString(), null);
                    saveSessions();
                }
                msg(p, "<red>Gagal teleport ke arena.");
                return;
            }
            clear(p);
            p.setGameMode(GameMode.SURVIVAL);
            if (type.equals("uhc")) registered.add(p.getUniqueId());
            else registered.remove(p.getUniqueId());
            msg(p, "<green>Kamu masuk arena. Barang survival disimpan.");
        }
    }

    private void start(Player admin) {
        if (running || !admin(admin)) return;
        Location arena = getConfig().getLocation("arena-uhc");
        if (arena == null || !arena.isWorldLoaded()) {
            msg(admin, "<red>Set arena Speed UHC dulu.");
            return;
        }
        List<Player> players = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (registered.contains(p.getUniqueId()) && hasSession(p) && !p.isDead()) players.add(p);
        }
        if (players.isEmpty()) {
            msg(admin, "<red>Belum ada yang gabung lewat /event.");
            return;
        }
        running = true;
        elapsed = 0;
        total = players.size();
        world = arena.getWorld();
        WorldBorder border = world.getWorldBorder();
        oldCenter = border.getCenter();
        oldSize = border.getSize();
        int radius = (int) Math.max(50, number("radius", 500));
        border.setCenter(arena);
        border.setSize(radius * 2.0);

        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (Player p : players) {
            alive.add(p.getUniqueId());
            clear(p);
            p.setGameMode(GameMode.SURVIVAL);
            if (getConfig().getBoolean("spread", true)) {
                int x = arena.getBlockX() + r.nextInt(-radius + 10, radius - 10);
                int z = arena.getBlockZ() + r.nextInt(-radius + 10, radius - 10);
                p.teleportAsync(new Location(world, x + 0.5, world.getHighestBlockYAt(x, z) + 1, z + 0.5));
            } else {
                p.teleportAsync(arena);
            }
        }
        registered.clear();
        set("open-uhc", false);
        Bukkit.broadcast(mm("<gold><bold>Speed UHC dimulai! <gray>Cari resource dulu."));
    }

    private void stop() {
        if (!running) return;
        running = false;
        if (endTask != null) endTask.cancel();
        world.getWorldBorder().setCenter(oldCenter);
        world.getWorldBorder().setSize(oldSize);
        List<UUID> players = new ArrayList<>(alive);
        alive.clear();
        players.addAll(spectators);
        spectators.clear();
        for (UUID id : players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) restore(p);
        }
        for (Player p : world.getPlayers()) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    }

    private void tick() {
        if (!running) return;
        elapsed++;
        long left = pvpSeconds() - elapsed;
        if (left == 0) Bukkit.broadcast(mm("<red><bold>PVP ON!"));

        WorldBorder border = world.getWorldBorder();
        long shrinkAt = (long) (number("shrink-start", 10) * 60);
        double min = Math.max(10, number("min-radius", 50)) * 2;
        if (elapsed == shrinkAt) Bukkit.broadcast(mm("<red>Border mulai menyusut!"));
        if (elapsed > shrinkAt && border.getSize() > min) {
            double step = Math.max(0, number("shrink-per-minute", 40)) * 2 / 60.0;
            border.setSize(Math.max(min, border.getSize() - step));
        }

        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj = board.registerNewObjective("uhc", Criteria.DUMMY, mm(text("uhc-title")));
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        obj.numberFormat(NumberFormat.blank());
        line(obj, "a", 4, "<gray>Waktu: <white>" + time(elapsed));
        line(obj, "b", 3, left > 0 ? "<yellow>PvP: <white>" + time(left) : "<red><bold>PvP ON");
        line(obj, "c", 2, "<aqua>Radius border: <white>" + Math.round(border.getSize() / 2));
        line(obj, "d", 1, "<green>Hidup: <white>" + alive.size());
        for (Player p : world.getPlayers()) p.setScoreboard(board);
    }

    private void line(Objective obj, String id, int order, String text) {
        Score score = obj.getScore(id);
        score.setScore(order);
        score.customName(mm(text));
    }

    private void eliminate(Player p) {
        if (!alive.remove(p.getUniqueId()) || !running || total < 2 || alive.size() > 1) return;
        String winner = alive.isEmpty() ? "-" : Bukkit.getOfflinePlayer(alive.iterator().next()).getName();
        Bukkit.broadcast(mm("<gold><bold>Pemenang Speed UHC: <white>" + winner));
        endTask = getServer().getScheduler().runTaskLater(this, this::stop, 100L);
    }

    private boolean inEvent(Player p) {
        return running && alive.contains(p.getUniqueId());
    }

    // Proteksi berlaku untuk peserta di arena yang belum bertanding (dan The Purge)
    private boolean locked(Player p, String key) {
        return hasSession(p) && !inEvent(p) && !on(key);
    }

    private boolean eventWorld(World w) {
        for (String key : List.of("arena-uhc", "arena-purge")) {
            Location l = getConfig().getLocation(key);
            if (l != null && l.isWorldLoaded() && w.equals(l.getWorld())) return true;
        }
        return false;
    }

    // ---------- Listener proteksi ----------

    @EventHandler
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)
                || !(e.getDamageSource().getCausingEntity() instanceof Player attacker)
                || attacker.equals(victim)) return;
        if (inEvent(attacker) || inEvent(victim)) {
            if (elapsed < pvpSeconds()) e.setCancelled(true);
        } else if (locked(attacker, "allow-hit") || locked(victim, "allow-hit")) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (locked(e.getPlayer(), "allow-break")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (locked(e.getPlayer(), "allow-place")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (locked(e.getPlayer(), "allow-place")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (locked(e.getPlayer(), "allow-break")) e.setCancelled(true);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if ((e.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
                || e.getAction() == org.bukkit.event.block.Action.PHYSICAL)
                && locked(e.getPlayer(), "allow-use")) {
            e.setUseInteractedBlock(Event.Result.DENY);
        }
    }

    @EventHandler
    public void onCommandUse(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (p.hasPermission("zuyaevent.admin") || !(hasSession(p) || eventWorld(p.getWorld()))) return;
        String cmd = e.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        cmd = cmd.substring(cmd.indexOf(':') + 1);
        for (String blocked : getConfig().getString("blacklist", BLACKLIST).split(",")) {
            if (blocked.trim().equals(cmd)) {
                e.setCancelled(true);
                msg(p, "<red>Command ini diblokir di arena.");
                return;
            }
        }
    }

    // ---------- Supaya barang event tidak terbawa keluar ----------

    @EventHandler
    public void onEnderChest(InventoryOpenEvent e) {
        if (e.getInventory().getType() == InventoryType.ENDER_CHEST
                && e.getPlayer() instanceof Player p && hasSession(p)) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onPortal(PlayerPortalEvent e) {
        if (hasSession(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onEntityPortal(EntityPortalEvent e) {
        if (eventWorld(e.getFrom().getWorld())) e.setCancelled(true);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (!hasSession(p) || restoring.contains(p.getUniqueId()) || eventWorld(p.getWorld())) return;
        getServer().getScheduler().runTask(this, () -> {
            registered.remove(p.getUniqueId());
            eliminate(p);
            restore(p);
        });
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        if (inEvent(e.getEntity())) spectators.add(e.getEntity().getUniqueId());
        eliminate(e.getEntity());
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!hasSession(p)) return;
        Location arena = getConfig().getLocation("arena-uhc");
        if (running && spectators.contains(p.getUniqueId()) && arena != null && arena.isWorldLoaded()) {
            e.setRespawnLocation(arena);
            getServer().getScheduler().runTask(this, () -> {
                if (spectators.contains(p.getUniqueId())) p.setGameMode(GameMode.SPECTATOR);
            });
        } else {
            getServer().getScheduler().runTask(this, () -> restore(p));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        registered.remove(e.getPlayer().getUniqueId());
        eliminate(e.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (hasSession(p)) getServer().getScheduler().runTask(this, () -> restore(p));
    }

    // ---------- Fitur Speed UHC ----------

    @EventHandler
    public void onRegen(EntityRegainHealthEvent e) {
        if (e.getEntity() instanceof Player p && inEvent(p)
                && e.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(BlockDropItemEvent e) {
        if (!inEvent(e.getPlayer())) return;
        for (Item item : e.getItems()) {
            ItemStack s = item.getItemStack();
            Material result = switch (s.getType()) {
                case RAW_IRON, IRON_ORE, DEEPSLATE_IRON_ORE -> Material.IRON_INGOT;
                case RAW_GOLD, GOLD_ORE, DEEPSLATE_GOLD_ORE -> Material.GOLD_INGOT;
                case RAW_COPPER, COPPER_ORE, DEEPSLATE_COPPER_ORE -> Material.COPPER_INGOT;
                case ANCIENT_DEBRIS -> Material.NETHERITE_SCRAP;
                default -> null;
            };
            if (result != null) item.setItemStack(new ItemStack(result, s.getAmount()));
        }
        if (Tag.LEAVES.isTagged(e.getBlockState().getType())) {
            e.getItems().removeIf(i -> i.getItemStack().getType() == Material.APPLE);
            rollApple(e.getBlock().getLocation());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDecay(LeavesDecayEvent e) {
        if (!running || !e.getBlock().getWorld().equals(world)) return;
        e.setCancelled(true);
        Location l = e.getBlock().getLocation();
        Collection<ItemStack> drops = e.getBlock().getDrops();
        e.getBlock().setType(Material.AIR);
        for (ItemStack s : drops) {
            if (s.getType() != Material.APPLE) world.dropItemNaturally(l, s);
        }
        rollApple(l);
    }

    private void rollApple(Location l) {
        if (ThreadLocalRandom.current().nextDouble(100) < number("apple-chance", 8)) {
            l.getWorld().dropItemNaturally(l, new ItemStack(Material.APPLE));
        }
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        ItemStack result = e.getInventory().getResult();
        if (result == null || !(e.getView().getPlayer() instanceof Player p) || !inEvent(p)) return;
        String type = result.getType().name();
        String key;
        if (type.endsWith("_SWORD")) key = "sword-enchant";
        else if (type.matches(".*_(PICKAXE|AXE|SHOVEL|HOE)")) key = "tool-enchant";
        else return;

        String[] parts = text(key).toLowerCase(Locale.ROOT).split(":");
        NamespacedKey id = NamespacedKey.fromString(parts[0]);
        if (parts[0].isBlank() || id == null) return;
        Enchantment ench = RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT).get(id);
        if (ench == null || !ench.canEnchantItem(result)) return;
        int level = parts.length > 1 && parts[1].matches("\\d{1,2}") ? Integer.parseInt(parts[1]) : 1;
        ItemStack copy = result.clone();
        copy.addUnsafeEnchantment(ench, Math.max(1, level));
        e.getInventory().setResult(copy);
    }

    // ---------- Bantuan ----------

    private boolean admin(Player p) { return p.hasPermission("zuyaevent.admin"); }

    private boolean mainWorld(World w) {
        String main = Bukkit.getWorlds().get(0).getName();
        return w.getName().equals(main) || w.getName().equals(main + "_nether") || w.getName().equals(main + "_the_end");
    }

    private boolean on(String key) { return getConfig().getBoolean(key, false); }

    private void set(String key, Object value) {
        getConfig().set(key, value);
        saveConfig();
    }

    private long pvpSeconds() { return (long) (number("pvp-minutes", 10) * 60); }

    private String text(String path) { return Objects.toString(getConfig().get(path), ""); }

    private double number(String path, double fallback) {
        try { return Double.parseDouble(text(path)); }
        catch (NumberFormatException ex) { return fallback; }
    }

    private static String time(long s) { return String.format("%02d:%02d", s / 60, s % 60); }

    private static Component mm(String s) { return MiniMessage.miniMessage().deserialize(s); }

    private static void msg(Player p, String s) { p.sendMessage(mm("<dark_gray>[<aqua>Event<dark_gray>] " + s)); }

    private static ActionButton button(String label, DialogActionCallback cb) {
        ClickCallback.Options opts = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build();
        return ActionButton.builder(mm(label)).width(180).action(DialogAction.customClick(cb, opts)).build();
    }

    private static void menu(Player p, String title, List<ActionButton> buttons, int columns) {
        show(p, DialogBase.builder(mm(title)).build(),
            DialogType.multiAction(buttons).columns(columns)
                .exitAction(ActionButton.builder(mm("Tutup")).build()).build());
    }

    private static void show(Player p, DialogBase base, DialogType type) {
        p.showDialog(Dialog.create(f -> f.empty().base(base).type(type)));
    }
}
