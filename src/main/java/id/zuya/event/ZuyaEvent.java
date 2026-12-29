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
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Firework;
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
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.*;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;
import java.util.concurrent.ThreadLocalRandom;

public final class ZuyaEvent extends JavaPlugin implements Listener {
    private static final String BLACKLIST = "home,homes,zhome,sethome,back,spawn,warp,rtp,tpa,tpaccept,tpahere,ec,enderchest,bp,backpack,ah,trade,pay,shop,sell,kit,mv,mvtp";
    private static final List<String> SETTINGS = List.of("uhc-title", "pvp-minutes", "apple-chance",
        "tool-enchant", "sword-enchant", "radius", "shrink-start", "shrink-per-minute", "min-radius");
    private boolean finished;
    private static final Map<String, PotionEffectType> EFFECTS = new LinkedHashMap<>();
    static {
        EFFECTS.put("speed", PotionEffectType.SPEED);
        EFFECTS.put("strength", PotionEffectType.STRENGTH);
        EFFECTS.put("regen", PotionEffectType.REGENERATION);
        EFFECTS.put("jump", PotionEffectType.JUMP_BOOST);
        EFFECTS.put("resistance", PotionEffectType.RESISTANCE);
        EFFECTS.put("fire", PotionEffectType.FIRE_RESISTANCE);
        EFFECTS.put("invis", PotionEffectType.INVISIBILITY);
        EFFECTS.put("vision", PotionEffectType.NIGHT_VISION);
        EFFECTS.put("glow", PotionEffectType.GLOWING);
    }
    private final Set<UUID> veinMining = new HashSet<>();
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
        if (cmd.getName().equals("event")) memberCommand(p, args);
        else adminCommand(p, args);
        return true;
    }

    private void memberCommand(Player p, String[] args) {
        if (args.length == 0) {
            memberMenu(p);
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "uhc" -> join(p, "uhc");
            case "purge" -> join(p, "purge");
            case "keluar" -> {
                if (hasSession(p)) leave(p);
                else msg(p, "<red>Kamu tidak sedang dalam event.");
            }
            default -> msg(p, "<gray>/event [uhc|purge|keluar]");
        }
    }

    private void adminCommand(Player p, String[] args) {
        if (!admin(p)) return;
        if (args.length == 0) {
            adminMenu(p);
            return;
        }
        String first = args[0].toLowerCase(Locale.ROOT);
        String second = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        String third = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        switch (first) {
            case "uhc" -> uhcCommand(p, second, args);
            case "purge" -> {
                switch (second) {
                    case "" -> purgeMenu(p);
                    case "open", "close" -> setOpen(p, "purge", second.equals("open"));
                    case "setevent" -> setArena(p, "purge", "The Purge");
                    default -> msg(p, "<gray>/zevent purge [open|close|setevent]");
                }
            }
            case "allow" -> {
                String value = args.length > 3 ? args[3].toLowerCase(Locale.ROOT) : "";
                if ((second.equals("staff") || second.equals("global"))
                        && List.of("hit", "break", "place", "use").contains(third)
                        && (value.equals("on") || value.equals("off"))) {
                    set((second.equals("staff") ? "staff-" : "") + "allow-" + third, value.equals("on"));
                    msg(p, "<green>Proteksi " + second + ": allow " + third + " = " + value);
                } else msg(p, "<gray>/zevent allow [staff|global] [hit|break|place|use] [on|off]");
            }
            case "blacklist" -> blacklistCommand(p, second, third);
            case "menang", "bunuh", "heal", "invsee", "effect" -> playerCommand(p, first, args);
            case "pulangkan" -> {
                sendAllHome();
                msg(p, "<green>Semua peserta online dipulangkan.");
            }
            default -> msg(p, "<gray>/zevent [uhc|purge|allow|blacklist|pulangkan|menang|bunuh|heal|invsee|effect]");
        }
    }

    private void uhcCommand(Player p, String action, String[] args) {
        switch (action) {
            case "" -> uhcMenu(p);
            case "start" -> {
                if (running) msg(p, "<red>Event sudah berjalan.");
                else start(p);
            }
            case "stop" -> {
                if (!running) msg(p, "<red>Event belum berjalan.");
                else {
                    stop();
                    msg(p, "<green>Speed UHC dihentikan.");
                }
            }
            case "open", "close" -> setOpen(p, "uhc", action.equals("open"));
            case "setevent" -> setArena(p, "uhc", "Speed UHC");
            case "veinmine", "animasi" -> {
                String value = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
                if (value.equals("on") || value.equals("off")) {
                    set(action, value.equals("on"));
                    msg(p, "<green>" + action + ": " + value);
                } else msg(p, "<gray>/zevent uhc " + action + " [on|off]");
            }
            case "mode" -> {
                String mode = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
                if (mode.equals("sebar") || mode.equals("titik")) {
                    set("spread", mode.equals("sebar"));
                    msg(p, "<green>Mode mulai: " + mode);
                } else msg(p, "<gray>/zevent uhc mode [sebar|titik]");
            }
            case "set" -> {
                String key = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
                if (args.length < 4 || !SETTINGS.contains(key)) {
                    msg(p, "<gray>/zevent uhc set [" + String.join("|", SETTINGS) + "] [nilai]");
                    return;
                }
                String value = String.join(" ", Arrays.copyOfRange(args, 3, args.length)).trim();
                boolean textKey = key.equals("uhc-title") || key.endsWith("-enchant");
                if (!textKey && !value.matches("\\d+(\\.\\d+)?")) {
                    msg(p, "<red>Nilai harus angka.");
                    return;
                }
                set(key, value);
                msg(p, "<green>" + key + " disimpan.");
            }
            default -> msg(p, "<gray>/zevent uhc [start|stop|open|close|setevent|mode|set|veinmine|animasi]");
        }
    }

    private void blacklistCommand(Player p, String action, String name) {
        List<String> list = new ArrayList<>();
        for (String s : getConfig().getString("blacklist", BLACKLIST).split(",")) {
            if (!s.isBlank()) list.add(s.trim());
        }
        if (action.equals("list")) {
            p.sendMessage(Component.text("Blacklist: " + String.join(", ", list)));
            return;
        }
        if (name.startsWith("/")) name = name.substring(1);
        if (name.isBlank() || !(action.equals("add") || action.equals("remove"))) {
            msg(p, "<gray>/zevent blacklist [list|add|remove] [command]");
            return;
        }
        list.remove(name);
        if (action.equals("add")) list.add(name);
        set("blacklist", String.join(",", list));
        msg(p, "<green>Blacklist diperbarui.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> options = List.of();
        if (cmd.getName().equals("event")) {
            if (args.length == 1) options = List.of("uhc", "purge", "keluar");
        } else if (sender.hasPermission("zuyaevent.admin")) {
            String first = args.length > 1 ? args[0].toLowerCase(Locale.ROOT) : "";
            String second = args.length > 2 ? args[1].toLowerCase(Locale.ROOT) : "";
            if (args.length == 1) {
                options = List.of("uhc", "purge", "allow", "blacklist", "pulangkan",
                    "menang", "bunuh", "heal", "invsee", "effect");
            } else if (args.length == 2) {
                options = switch (first) {
                    case "uhc" -> List.of("start", "stop", "open", "close", "setevent", "mode", "set",
                        "veinmine", "animasi");
                    case "purge" -> List.of("open", "close", "setevent");
                    case "allow" -> List.of("staff", "global");
                    case "blacklist" -> List.of("list", "add", "remove");
                    case "menang", "bunuh", "heal", "invsee", "effect" ->
                        Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
                    default -> List.of();
                };
            } else if (args.length == 3) {
                if (first.equals("effect")) {
                    List<String> names = new ArrayList<>(EFFECTS.keySet());
                    names.add("clear");
                    options = names;
                } else if (first.equals("uhc") && second.equals("mode")) options = List.of("sebar", "titik");
                else if (first.equals("uhc") && second.equals("set")) options = SETTINGS;
                else if (first.equals("uhc") && (second.equals("veinmine") || second.equals("animasi"))) {
                    options = List.of("on", "off");
                }
                else if (first.equals("allow")) options = List.of("hit", "break", "place", "use");
            } else if (args.length == 4 && first.equals("allow")) {
                options = List.of("on", "off");
            }
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }

    // ---------- Aksi bersama (menu dan command) ----------

    private void leave(Player p) {
        registered.remove(p.getUniqueId());
        eliminate(p);
        restore(p);
    }

    private void sendAllHome() {
        stop();
        registered.clear();
        for (Player other : Bukkit.getOnlinePlayers()) restore(other);
    }

    private void setOpen(Player p, String type, boolean open) {
        set("open-" + type, open);
        msg(p, "<green>Pendaftaran " + type + ": " + (open ? "ON" : "OFF"));
    }

    private void setArena(Player p, String type, String name) {
        if (mainWorld(p.getWorld())) {
            msg(p, "<red>Lokasi event tidak boleh di world utama.");
        } else {
            set("arena-" + type, p.getLocation());
            msg(p, "<green>Lokasi event " + name + " disimpan.");
        }
    }

    // ---------- Menu ----------

    private void memberMenu(Player p) {
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button(on("open-uhc") ? "<green>⚔ Speed UHC (Gabung)" : "<gray>🔒 Speed UHC (Tutup)", (v, a) -> join(p, "uhc")));
        buttons.add(button(on("open-purge") ? "<red>☠ The Purge (Gabung)" : "<gray>🔒 The Purge (Tutup)", (v, a) -> join(p, "purge")));
        if (hasSession(p)) {
            buttons.add(button("<yellow>⏏ Keluar event", (v, a) -> leave(p)));
        }
        menu(p, "<gradient:#00e5ff:#b388ff><bold>EVENT ZUYA", buttons, 1);
    }

    private void adminMenu(Player p) {
        if (!admin(p)) return;
        menu(p, "<gradient:#00e5ff:#b388ff><bold>ADMIN EVENT", List.of(
            button("<green>⚔ Speed UHC", (v, a) -> uhcMenu(p)),
            button("<red>☠ The Purge", (v, a) -> purgeMenu(p)),
            button("<aqua>👥 Kelola player", (v, a) -> playerList(p, "PILIH PLAYER",
                new ArrayList<>(Bukkit.getOnlinePlayers()), t -> playerMenu(p, t), () -> adminMenu(p))),
            button("<yellow>⏏ Pulangkan semua", (v, a) -> {
                if (!admin(p)) return;
                sendAllHome();
                adminMenu(p);
            })
        ), 1);
    }

    private void uhcMenu(Player p) {
        if (!admin(p)) return;
        boolean spread = getConfig().getBoolean("spread", true);
        menu(p, "<green><bold>SPEED UHC", List.of(
            button(running ? "<red>■ Stop event" : "<green>▶ Mulai event", (v, a) -> {
                if (!admin(p)) return;
                if (running) stop(); else start(p);
            }),
            toggle(p, "open-uhc", "Pendaftaran", () -> uhcMenu(p)),
            toggle(p, "veinmine", "Veinmine", () -> uhcMenu(p)),
            toggle(p, "animasi", "Animasi", () -> uhcMenu(p)),
            button("<gold>★ Set pemenang", (v, a) -> {
                if (!admin(p)) return;
                List<Player> list = new ArrayList<>(Bukkit.getOnlinePlayers());
                list.removeIf(t -> !participant(t));
                if (!running || list.isEmpty()) msg(p, "<red>Event belum berjalan atau tidak ada peserta.");
                else playerList(p, "SET PEMENANG", list, t -> setWinner(p, t), () -> uhcMenu(p));
            }),
            button("<yellow>⚙ Pengaturan & border", (v, a) -> settings(p)),
            button(spread ? "<green>⇄ Mode: Sebar" : "<aqua>◎ Mode: Satu titik", (v, a) -> {
                if (!admin(p)) return;
                set("spread", !spread);
                uhcMenu(p);
            }),
            arenaButton(p, "uhc", "Speed UHC", () -> uhcMenu(p)),
            button("<light_purple>🛡 Proteksi & command", (v, a) -> protectionMenu(p, () -> uhcMenu(p))),
            button("<gray>← Kembali", (v, a) -> adminMenu(p))
        ), 2);
    }

    private void purgeMenu(Player p) {
        if (!admin(p)) return;
        menu(p, "<red><bold>THE PURGE", List.of(
            toggle(p, "open-purge", "Pendaftaran", () -> purgeMenu(p)),
            arenaButton(p, "purge", "The Purge", () -> purgeMenu(p)),
            button("<light_purple>🛡 Proteksi & command", (v, a) -> protectionMenu(p, () -> purgeMenu(p))),
            button("<gray>← Kembali", (v, a) -> adminMenu(p))
        ), 2);
    }

    private void protectionMenu(Player p, Runnable back) {
        if (!admin(p)) return;
        menu(p, "<light_purple><bold>PROTEKSI EVENT", List.of(
            button("<gold>★ Staff", (v, a) -> groupMenu(p, "staff-", "STAFF", () -> protectionMenu(p, back))),
            button("<aqua>☺ Global", (v, a) -> groupMenu(p, "", "GLOBAL", () -> protectionMenu(p, back))),
            button("<red>⌨ Blacklist command", (v, a) -> blacklistMenu(p, back)),
            button("<gray>← Kembali", (v, a) -> back.run())
        ), 2);
    }

    private void groupMenu(Player p, String prefix, String name, Runnable back) {
        if (!admin(p)) return;
        Runnable self = () -> groupMenu(p, prefix, name, back);
        menu(p, "<light_purple><bold>PROTEKSI " + name, List.of(
            toggle(p, prefix + "allow-hit", "Pukul player", self),
            toggle(p, prefix + "allow-break", "Hancurkan block", self),
            toggle(p, prefix + "allow-place", "Taruh block", self),
            toggle(p, prefix + "allow-use", "Pakai block", self),
            button("<gray>← Kembali", (v, a) -> back.run())
        ), 2);
    }

    private void blacklistMenu(Player p, Runnable back) {
        DialogBase base = DialogBase.builder(mm("<red><bold>Blacklist Command"))
            .inputs(List.of(DialogInput.text("list", mm("Tanpa /, pisahkan dengan koma"))
                .initial(getConfig().getString("blacklist", BLACKLIST)).maxLength(1000).build()))
            .build();
        show(p, base, DialogType.confirmation(
            button("<green>Simpan", (v, a) -> {
                String value = v.getText("list");
                if (value != null && admin(p)) set("blacklist", value.toLowerCase(Locale.ROOT));
                protectionMenu(p, back);
            }),
            button("<gray>Batal", (v, a) -> protectionMenu(p, back))));
    }

    private ActionButton toggle(Player p, String key, String name, Runnable back) {
        return button(name + (on(key) ? ": <green>ON" : ": <red>OFF"), (v, a) -> {
            if (!admin(p)) return;
            set(key, !on(key));
            back.run();
        });
    }

    private ActionButton arenaButton(Player p, String type, String name, Runnable back) {
        return button("<aqua>⌖ Set lokasi event " + name, (v, a) -> {
            if (!admin(p)) return;
            setArena(p, type, name);
            back.run();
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
                    uhcMenu(p);
                }),
                button("<gray>Batal", (v, a) -> uhcMenu(p))));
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
            msg(p, "<red>Lokasi event belum diatur admin.");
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
                msg(p, "<red>Gagal teleport ke event.");
                return;
            }
            clear(p);
            p.setGameMode(GameMode.SURVIVAL);
            if (type.equals("uhc")) registered.add(p.getUniqueId());
            else registered.remove(p.getUniqueId());
            msg(p, "<green>Kamu masuk event. Barang survival disimpan.");
        }
    }

    private void start(Player admin) {
        if (running || !admin(admin)) return;
        Location arena = getConfig().getLocation("arena-uhc");
        if (arena == null || !arena.isWorldLoaded()) {
            msg(admin, "<red>Set lokasi event Speed UHC dulu.");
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
        finished = false;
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
        announce(world, mm("<gold><bold>Speed UHC dimulai! <gray>Cari resource dulu."));
        if (on("animasi")) for (Player p : players) {
            title(p, "<gold><bold>SPEED UHC", "<gray>Cari resource dulu!", Sound.UI_TOAST_CHALLENGE_COMPLETE);
        }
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
        if (left == 0) pvpAlert();
        if (on("animasi") && left > 0 && left <= 5) {
            for (Player p : world.getPlayers()) {
                title(p, "<yellow><bold>" + left, "<gray>PvP segera aktif", Sound.BLOCK_NOTE_BLOCK_PLING);
            }
        }

        WorldBorder border = world.getWorldBorder();
        long shrinkAt = (long) (number("shrink-start", 10) * 60);
        double min = Math.max(10, number("min-radius", 50)) * 2;
        if (elapsed == shrinkAt) announce(world, mm("<red>Border mulai menyusut!"));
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

    // Pesan hanya untuk pemain di world arena
    private static void announce(World w, Component message) {
        for (Player p : w.getPlayers()) p.sendMessage(message);
    }

    private void pvpAlert() {
        Title title = Title.title(mm("<red><bold>PVP AKTIF!!!"), Component.empty());
        for (Player p : world.getPlayers()) {
            p.showTitle(title);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 1f, 1f);
        }
    }

    private void line(Objective obj, String id, int order, String text) {
        Score score = obj.getScore(id);
        score.setScore(order);
        score.customName(mm(text));
    }

    private void eliminate(Player p) {
        if (!alive.remove(p.getUniqueId()) || !running || finished || total < 2 || alive.size() > 1) return;
        declareWinner(alive.isEmpty() ? null : alive.iterator().next());
    }

    private void declareWinner(UUID id) {
        finished = true;
        String winner = id == null ? "-" : Bukkit.getOfflinePlayer(id).getName();
        announce(world, mm("<gold><bold>Pemenang Speed UHC: <white>" + winner));
        if (id != null) celebrate(Bukkit.getPlayer(id));
        endTask = getServer().getScheduler().runTaskLater(this, this::stop, 100L);
    }

    private boolean participant(Player p) {
        return alive.contains(p.getUniqueId()) || spectators.contains(p.getUniqueId());
    }

    private void setWinner(Player admin, Player target) {
        if (!admin(admin)) return;
        if (!running || finished) msg(admin, "<red>Event belum berjalan atau sudah ada pemenang.");
        else if (!target.isOnline() || !participant(target)) msg(admin, "<red>Player itu bukan peserta.");
        else declareWinner(target.getUniqueId());
    }

    // ---------- Kelola player ----------

    private void playerCommand(Player p, String action, String[] args) {
        Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
        if (target == null) {
            msg(p, "<gray>/zevent " + action + " [nama player online]");
            return;
        }
        switch (action) {
            case "menang" -> setWinner(p, target);
            case "bunuh" -> kill(p, target);
            case "heal" -> heal(p, target);
            case "invsee" -> invsee(p, target);
            case "effect" -> {
                String name = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
                if (name.equals("clear")) {
                    clearEffects(p, target);
                    return;
                }
                PotionEffectType type = EFFECTS.get(name);
                if (type == null) {
                    msg(p, "<gray>/zevent effect [nama] [" + String.join("|", EFFECTS.keySet()) + "|clear] [level] [detik]");
                    return;
                }
                int level = 1;
                int seconds = 60;
                try {
                    if (args.length > 3) level = Integer.parseInt(args[3]);
                    if (args.length > 4) seconds = Integer.parseInt(args[4]);
                } catch (NumberFormatException ex) {
                    msg(p, "<red>Level dan detik harus angka.");
                    return;
                }
                giveEffect(p, target, type, Math.max(1, Math.min(10, level)), Math.max(1, Math.min(3600, seconds)));
            }
        }
    }

    private void kill(Player admin, Player target) {
        if (!admin(admin) || !target.isOnline() || target.isDead()) return;
        target.setHealth(0);
        msg(admin, "<green>" + target.getName() + " dibunuh.");
    }

    private void heal(Player admin, Player target) {
        if (!admin(admin) || !target.isOnline()) return;
        if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "essentials:heal " + target.getName())) {
            msg(admin, "<red>Command heal Essentials tidak ditemukan.");
        }
    }

    private void invsee(Player admin, Player target) {
        if (!admin(admin) || !target.isOnline()) return;
        if (!admin.performCommand("invsee " + target.getName())) {
            msg(admin, "<red>Command invsee tidak ditemukan.");
        }
    }

    private void giveEffect(Player admin, Player target, PotionEffectType type, int level, int seconds) {
        if (!admin(admin) || !target.isOnline()) return;
        target.addPotionEffect(new PotionEffect(type, seconds * 20, level - 1));
        msg(admin, "<green>Effect diberikan ke " + target.getName() + ".");
    }

    private void clearEffects(Player admin, Player target) {
        if (!admin(admin) || !target.isOnline()) return;
        for (PotionEffect effect : target.getActivePotionEffects()) target.removePotionEffect(effect.getType());
        msg(admin, "<green>Effect " + target.getName() + " dihapus.");
    }

    private void playerList(Player p, String title, List<Player> players, Consumer<Player> pick, Runnable back) {
        if (!admin(p)) return;
        List<ActionButton> buttons = new ArrayList<>();
        for (Player target : players) {
            buttons.add(button("<white>" + target.getName(), (v, a) -> pick.accept(target)));
        }
        buttons.add(button("<gray>← Kembali", (v, a) -> back.run()));
        menu(p, "<aqua><bold>" + title, buttons, 2);
    }

    private void playerMenu(Player p, Player target) {
        if (!admin(p)) return;
        menu(p, "<aqua><bold>" + target.getName(), List.of(
            button("<green>❤ Heal", (v, a) -> heal(p, target)),
            button("<red>☠ Bunuh", (v, a) -> menu(p, "<red><bold>Bunuh " + target.getName() + "?", List.of(
                button("<red>Ya, bunuh", (v2, a2) -> kill(p, target)),
                button("<gray>Batal", (v2, a2) -> playerMenu(p, target))
            ), 2)),
            button("<yellow>🎒 Invsee", (v, a) -> invsee(p, target)),
            button("<light_purple>✦ Effect", (v, a) -> effectMenu(p, target)),
            button("<gray>← Kembali", (v, a) -> adminMenu(p))
        ), 2);
    }

    private void effectMenu(Player p, Player target) {
        if (!admin(p)) return;
        List<ActionButton> buttons = new ArrayList<>();
        EFFECTS.forEach((name, type) -> buttons.add(button("<aqua>" + name, (v, a) -> effectLevelMenu(p, target, name, type))));
        buttons.add(button("<red>Hapus semua effect", (v, a) -> clearEffects(p, target)));
        buttons.add(button("<gray>← Kembali", (v, a) -> playerMenu(p, target)));
        menu(p, "<light_purple><bold>EFFECT " + target.getName(), buttons, 2);
    }

    private void effectLevelMenu(Player p, Player target, String name, PotionEffectType type) {
        if (!admin(p)) return;
        menu(p, "<light_purple><bold>" + name, List.of(
            button("Level 1 - 30 detik", (v, a) -> giveEffect(p, target, type, 1, 30)),
            button("Level 1 - 5 menit", (v, a) -> giveEffect(p, target, type, 1, 300)),
            button("Level 2 - 30 detik", (v, a) -> giveEffect(p, target, type, 2, 30)),
            button("Level 2 - 5 menit", (v, a) -> giveEffect(p, target, type, 2, 300)),
            button("<gray>← Kembali", (v, a) -> effectMenu(p, target))
        ), 2);
    }

    private boolean inEvent(Player p) {
        return running && alive.contains(p.getUniqueId());
    }

    // Proteksi berlaku untuk peserta dan siapa pun di world arena, kecuali yang sedang bertanding
    private boolean locked(Player p, String key) {
        if (inEvent(p) || !(hasSession(p) || eventWorld(p.getWorld()))) return false;
        boolean staff = admin(p) || p.hasPermission("zuyaevent.staff");
        return !on(staff ? "staff-" + key : key);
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
        } else if (locked(attacker, "allow-hit")) {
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
        boolean deadSpectator = spectators.contains(p.getUniqueId()) && !p.isDead();
        if (!deadSpectator && (p.hasPermission("zuyaevent.admin")
                || !(hasSession(p) || eventWorld(p.getWorld())))) return;
        String cmd = e.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        cmd = cmd.substring(cmd.indexOf(':') + 1);
        for (String blocked : getConfig().getString("blacklist", BLACKLIST).split(",")) {
            if (!blocked.trim().equals(cmd)) continue;
            if (deadSpectator) {
                // Sudah mati: pulangkan barang dulu, baru command dijalankan
                restore(p);
                if (hasSession(p)) e.setCancelled(true);
            } else {
                e.setCancelled(true);
                msg(p, "<red>Command ini diblokir di event.");
            }
            return;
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
        World w = e.getEntity().getWorld();
        Component death = e.deathMessage();
        if (death != null && eventWorld(w)) {
            e.deathMessage(null);
            announce(w, death);
        }
        if (inEvent(e.getEntity())) {
            spectators.add(e.getEntity().getUniqueId());
            if (on("animasi")) w.strikeLightningEffect(e.getEntity().getLocation());
        }
        eliminate(e.getEntity());
    }

    @EventHandler
    public void onAdvancement(org.bukkit.event.player.PlayerAdvancementDoneEvent e) {
        World w = e.getPlayer().getWorld();
        Component message = e.message();
        if (message != null && eventWorld(w)) {
            e.message(null);
            announce(w, message);
        }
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

    // ---------- Vein miner ----------

    @EventHandler(ignoreCancelled = true, priority = org.bukkit.event.EventPriority.MONITOR)
    public void onVein(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (!on("veinmine") || !inEvent(p) || veinMining.contains(p.getUniqueId())) return;
        Block first = e.getBlock();
        Object ore = oreGroup(first.getType());
        if (ore == null || first.getDrops(p.getInventory().getItemInMainHand()).isEmpty()) return;

        // Cari ore sejenis yang menempel (termasuk diagonal), maksimal 64 blok
        Set<Block> found = new LinkedHashSet<>();
        Deque<Block> queue = new ArrayDeque<>();
        found.add(first);
        queue.add(first);
        while (!queue.isEmpty() && found.size() < 64) {
            Block current = queue.poll();
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        Block next = current.getRelative(x, y, z);
                        if (found.size() < 64 && ore.equals(oreGroup(next.getType())) && found.add(next)) {
                            queue.add(next);
                        }
                    }
                }
            }
        }
        found.remove(first);
        getServer().getScheduler().runTask(this, () -> mineVein(p, found, ore));
    }

    private void mineVein(Player p, Set<Block> blocks, Object ore) {
        veinMining.add(p.getUniqueId());
        try {
            for (Block b : blocks) {
                if (!p.isOnline() || p.isDead() || !inEvent(p)) break;
                if (!ore.equals(oreGroup(b.getType()))) continue;
                if (b.getDrops(p.getInventory().getItemInMainHand()).isEmpty()) break;
                if (on("animasi")) b.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, b.getLocation().add(0.5, 0.5, 0.5), 8, 0.3, 0.3, 0.3);
                p.breakBlock(b);
            }
        } finally {
            veinMining.remove(p.getUniqueId());
        }
    }

    private static Object oreGroup(Material m) {
        for (Tag<Material> tag : List.of(Tag.COAL_ORES, Tag.IRON_ORES, Tag.COPPER_ORES, Tag.GOLD_ORES,
                Tag.REDSTONE_ORES, Tag.LAPIS_ORES, Tag.DIAMOND_ORES, Tag.EMERALD_ORES)) {
            if (tag.isTagged(m)) return tag;
        }
        return m == Material.NETHER_QUARTZ_ORE || m == Material.ANCIENT_DEBRIS ? m : null;
    }

    // ---------- Animasi ----------

    private static void title(Player p, String main, String sub, Sound sound) {
        p.showTitle(Title.title(mm(main), mm(sub)));
        p.playSound(p.getLocation(), sound, 1f, 1f);
    }

    private void celebrate(Player winner) {
        if (winner == null || !on("animasi")) return;
        title(winner, "<gold><bold>JUARA!", "<yellow>Kamu pemenang Speed UHC", Sound.UI_TOAST_CHALLENGE_COMPLETE);
        for (long delay = 0; delay < 80; delay += 20) {
            getServer().getScheduler().runTaskLater(this, () -> {
                if (!running || !winner.isOnline() || !winner.getWorld().equals(world)) return;
                world.spawn(winner.getLocation(), Firework.class, fw -> {
                    FireworkMeta meta = fw.getFireworkMeta();
                    meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL_LARGE)
                        .withColor(Color.AQUA, Color.PURPLE).build());
                    meta.setPower(1);
                    fw.setFireworkMeta(meta);
                    fw.addScoreboardTag("zuyaevent");
                });
            }, delay);
        }
    }

    @EventHandler
    public void onFireworkDamage(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Firework fw && fw.getScoreboardTags().contains("zuyaevent")) {
            e.setCancelled(true);
        }
    }

    // ---------- Bantuan ----------

    private boolean admin(Player p) { return p.hasPermission("zuyaevent.admin"); }

    private boolean mainWorld(World w) {
        String main = Bukkit.getWorlds().get(0).getName();
        return w.getName().equals(main) || w.getName().equals(main + "_nether") || w.getName().equals(main + "_the_end");
    }

    private boolean on(String key) { return getConfig().getBoolean(key, key.startsWith("staff-") || key.equals("veinmine") || key.equals("animasi")); }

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
