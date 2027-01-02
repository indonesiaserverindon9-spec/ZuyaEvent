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
import org.bukkit.attribute.AttributeModifier;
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
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionType;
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
        "tool-enchant", "sword-enchant", "border-size", "border-damage", "border-warning", "purge-title", "shrink-start", "shrink-per-minute", "min-radius",
        "airdrop-minutes", "deathmatch-minutes");
    private boolean finished;
    private BukkitTask countdown;
    private boolean shrinking;
    private int oldWarning;
    private double oldDamage, oldBuffer;
    private final List<Block> lootChests = new ArrayList<>();
    private static final List<String> TIERS = List.of("common", "rare", "epic", "admin");
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, Integer> purgeKills = new HashMap<>();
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
    // The Purge: pendaftar -> kit (mace/sword)
    private final Map<UUID, String> purgeKit = new HashMap<>();
    private final Set<UUID> purgeAlive = new HashSet<>();
    private final Set<UUID> purgeSpectators = new HashSet<>();
    // Pemain yang di-kick, berlaku sampai event itu selesai
    private final Set<UUID> kickedUhc = new HashSet<>();
    private final Set<UUID> kickedPurge = new HashSet<>();
    // Yang di-unkick selagi offline, dikabari saat masuk server
    private final Set<UUID> unkickUhc = new HashSet<>();
    private final Set<UUID> unkickPurge = new HashSet<>();
    private KillAnim killAnim;
    // Korban yang sedang menonton animasi sebelum benar-benar mati
    private record Dying(UUID killer, Location at, GameMode mode, BukkitTask task) {}
    private final Map<UUID, Dying> dying = new HashMap<>();
    private UUID finishingKiller;
    private final Lens lens = new Lens();
    // Resistance milik korban sebelum animasi, dikembalikan setelahnya
    private final Map<UUID, PotionEffect> oldResistance = new HashMap<>();
    private BukkitTask purgeCountdown;
    private BukkitTask purgeEndTask;
    private boolean purgeRunning, purgeFinished, purgeShrinking, purgeDeathmatch;
    private int purgeElapsed, purgeTotal, purgeOldWarning;
    private World purgeWorld;
    private Location purgeOldCenter;
    private double purgeOldSize, purgeOldDamage, purgeOldBuffer;
    private Extras extras;
    private File sessionFile;
    private YamlConfiguration sessions;
    private BukkitTask endTask;
    private boolean running;
    private int elapsed;
    private int total;
    private World world;
    private Location oldCenter;
    private double oldSize;

    private BedWars bedwars;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sessionFile = new File(getDataFolder(), "sessions.yml");
        sessions = YamlConfiguration.loadConfiguration(sessionFile);
        getServer().getPluginManager().registerEvents(this, this);
        extras = new Extras(this);
        killAnim = new KillAnim(this);
        bedwars = new BedWars(this);
        getServer().getPluginManager().registerEvents(bedwars, this);
        getCommand("bedwars").setExecutor(bedwars);
        getCommand("bedwars").setTabCompleter(bedwars);
        getServer().getPluginManager().registerEvents(extras, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
        getServer().getScheduler().runTask(this, this::applyLobby);
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (hasSession(p) && !p.isDead() && eventWorld(p.getWorld())) eventHearts(p);
            }
        }, 20L, 20L);
    }

    @Override
    public void onDisable() {
        if (bedwars != null) bedwars.stop();
        if (killAnim != null) killAnim.clear();
        stop();
        stopPurge();
        // Korban di world biasa yang masih menonton: kembalikan seperti semula
        dying.forEach((id, d) -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                dropRig(p);
                p.teleport(d.at());
                p.setGameMode(d.mode());
            }
        });
        dying.clear();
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
            case "purge" -> {
                join(p, "purge");
            }
            case "top" -> extras.top(p);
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
            case "animkill" -> {
                if (second.equals("on") || second.equals("off")) set("world-kill-animasi", second.equals("on"));
                else if (second.isEmpty()) set("world-kill-animasi", !on("world-kill-animasi"));
                else {
                    msg(p, "<gray>/zevent animkill [on|off]");
                    return;
                }
                msg(p, "<green>Animasi kill di world biasa: " + (on("world-kill-animasi") ? "ON" : "<red>OFF"));
            }
            case "tes" -> TesMannequin.run(this, p);
            case "fist" -> {
                Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : p;
                if (target == null) msg(p, "<red>Player tidak online.");
                else {
                    target.getInventory().addItem(killAnim.fistItem()).values()
                        .forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
                    msg(p, "<green>Fist diberikan ke " + target.getName() + ".");
                }
            }
            case "purge" -> {
                switch (second) {
                    case "" -> purgeMenu(p);
                    case "open" -> {
                        if (third.equals("mace") || third.equals("sword")) choosePurgeKit(p, third);
                        else kitMenu(p);
                    }
                    case "close" -> setOpen(p, "purge", false);
                    case "setevent" -> setArena(p, "purge", "The Purge");
                    case "start" -> startPurge(p);
                    case "stop" -> {
                        if (!purgeRunning && purgeCountdown == null) msg(p, "<red>The Purge belum berjalan.");
                        else {
                            stopPurge();
                            msg(p, "<green>The Purge dihentikan.");
                        }
                    }
                    default -> msg(p, "<gray>/zevent purge [start|stop|open|close|setevent]");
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
            case "loot" -> lootCommand(p, args);
            case "tunggu" -> lobbyCommand(p, args);
            case "menang", "bunuh", "heal", "invsee", "effect" -> playerCommand(p, first, args);
            case "pulangkan" -> {
                sendAllHome();
                msg(p, "<green>Semua peserta online dipulangkan.");
            }
            default -> msg(p, "<gray>/zevent [uhc|purge|allow|blacklist|pulangkan|menang|bunuh|heal|invsee|effect|loot]");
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
                if (!running && countdown == null) msg(p, "<red>Event belum berjalan.");
                else {
                    stop();
                    msg(p, "<green>Speed UHC dihentikan.");
                }
            }
            case "open", "close" -> setOpen(p, "uhc", action.equals("open"));
            case "setevent" -> setArena(p, "uhc", "Speed UHC");
            case "veinmine", "animasi", "timber", "masak", "kill", "kit", "head", "airdrop", "deathmatch" -> {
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
                boolean textKey = key.endsWith("-title") || key.endsWith("-enchant");
                if (!textKey && !value.matches("\\d+(\\.\\d+)?")) {
                    msg(p, "<red>Nilai harus angka.");
                    return;
                }
                set(key, value);
                msg(p, "<green>" + key + " disimpan.");
            }
            default -> msg(p, "<gray>/zevent uhc [start|stop|open|close|setevent|mode|set|veinmine|animasi|timber|masak|kill|kit|head|airdrop|deathmatch]");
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
                    "menang", "bunuh", "heal", "invsee", "effect", "loot", "tunggu", "fist", "animkill", "tes");
            } else if (args.length == 2) {
                options = switch (first) {
                    case "uhc" -> List.of("start", "stop", "open", "close", "setevent", "mode", "set",
                        "veinmine", "animasi", "timber", "masak", "kill",
                        "kit", "head", "airdrop", "deathmatch");
                    case "purge" -> List.of("start", "stop", "open", "close", "setevent");
                    case "animkill" -> List.of("on", "off");
                    case "allow" -> List.of("staff", "global");
                    case "blacklist" -> List.of("list", "add", "remove");
                    case "menang", "bunuh", "heal", "invsee", "effect", "fist" ->
                        Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
                    case "loot" -> List.of("drop", "set", "reset", "chance", "mode");
                    case "tunggu" -> List.of("preview", "set", "lantai", "border");
                    default -> List.of();
                };
            } else if (args.length == 3) {
                if (first.equals("loot")) options = TIERS;
                else if (first.equals("effect")) {
                    List<String> names = new ArrayList<>(EFFECTS.keySet());
                    names.add("clear");
                    options = names;
                } else if (first.equals("uhc") && second.equals("mode")) options = List.of("sebar", "titik");
                else if (first.equals("uhc") && second.equals("set")) options = SETTINGS;
                else if (first.equals("uhc") && List.of("veinmine", "animasi", "timber", "masak", "kill", "kit", "head", "airdrop", "deathmatch")
                    .contains(second)) {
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
        if (bedwars.playing(p)) {
            bedwars.leave(p);
            return;
        }
        finishDeath(p);
        UUID id = p.getUniqueId();
        registered.remove(id);
        purgeKit.remove(id);
        spectators.remove(id);
        purgeSpectators.remove(id);
        extras.combatLog(p);
        eliminate(p);
        eliminatePurge(p);
        restore(p);
    }

    private void sendAllHome() {
        bedwars.stop();
        stop();
        stopPurge();
        registered.clear();
        purgeKit.clear();
        for (Player other : Bukkit.getOnlinePlayers()) restore(other);
    }

    private void setOpen(Player p, String type, boolean open) {
        set("open-" + type, open);
        msg(p, "<green>Pendaftaran " + type + ": " + (open ? "ON" : "OFF"));
    }

    private int lobbySize() {
        return (int) Math.max(5, Math.min(101, number("lobby-size", 15)));
    }

    void applyLobby() {
        Location spot = getConfig().getLocation("arena-uhc");
        if (running || !on("lobby-border") || spot == null || !spot.isWorldLoaded()) return;
        WorldBorder border = spot.getWorld().getWorldBorder();
        border.setCenter(spot);
        border.setSize(lobbySize());
        border.setWarningDistance(0);
    }

    void applyPurgeLobby() {
        Location spot = getConfig().getLocation("arena-purge");
        if (purgeRunning || !on("lobby-border") || spot == null || !spot.isWorldLoaded()) return;
        if (running && spot.getWorld().equals(world)) return;
        WorldBorder border = spot.getWorld().getWorldBorder();
        border.setCenter(spot);
        border.setSize(lobbySize());
        border.setWarningDistance(0);
    }

    private void saveLobby(Location at) {
        saveLobby(at, "uhc");
    }

    private void saveLobby(Location at, String type) {
        Location spot = new Location(at.getWorld(), at.getBlockX() + 0.5, at.getBlockY(), at.getBlockZ() + 0.5,
            at.getYaw(), 0);
        set("arena-" + type, spot);
        if (on("lobby-floor")) {
            int half = lobbySize() / 2;
            for (int x = -half; x <= half; x++) {
                for (int z = -half; z <= half; z++) {
                    spot.getWorld().getBlockAt(spot.getBlockX() + x, spot.getBlockY() - 1, spot.getBlockZ() + z)
                        .setType(Material.BEDROCK);
                }
            }
        }
        if (type.equals("uhc")) applyLobby(); else applyPurgeLobby();
    }

    private void preview(Player p, int size) {
        WorldBorder border = Bukkit.createWorldBorder();
        border.setCenter(p.getLocation().getBlockX() + 0.5, p.getLocation().getBlockZ() + 0.5);
        border.setSize(Math.max(5, Math.min(101, size)));
        border.setWarningDistance(0);
        p.setWorldBorder(border);
        getServer().getScheduler().runTaskLater(this, () -> {
            if (p.isOnline() && p.getWorldBorder() == border) p.setWorldBorder(null);
        }, 300L);
    }

    private void waitingBoard(String type, String fallback) {
        Location spot = getConfig().getLocation("arena-" + type);
        if (spot == null || !spot.isWorldLoaded() || spot.getWorld().getPlayers().isEmpty()) return;
        String name = text(type + "-title");
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj = board.registerNewObjective(type, Criteria.DUMMY, mm(name.isBlank() ? fallback : name));
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        obj.numberFormat(NumberFormat.blank());
        line(obj, "a", 2, "<gray>Menunggu event dimulai");
        line(obj, "b", 1, "<green>Pemain: <white>" + spot.getWorld().getPlayers().size());
        for (Player p : spot.getWorld().getPlayers()) p.setScoreboard(board);
    }

    @EventHandler
    public void onLeaveEventWorld(org.bukkit.event.player.PlayerChangedWorldEvent e) {
        if (eventWorld(e.getFrom()) && !eventWorld(e.getPlayer().getWorld())) {
            e.getPlayer().setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
    }

    private void lobbyCommand(Player p, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        String value = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        try {
            switch (action) {
                case "" -> lobbyMenu(p);
                case "preview" -> preview(p, value.isEmpty() ? lobbySize() : Integer.parseInt(value));
                case "set" -> {
                    Location at = p.getLocation();
                    if (args.length >= 6) {
                        at = new Location(p.getWorld(), Integer.parseInt(args[3]), Integer.parseInt(args[4]),
                            Integer.parseInt(args[5]));
                    }
                    if (mainWorld(at.getWorld())) {
                        msg(p, "<red>Titik tunggu tidak boleh di world utama.");
                        return;
                    }
                    if (running || countdown != null) {
                        msg(p, "<red>Stop event dulu.");
                        return;
                    }
                    if (!value.isEmpty()) set("lobby-size", Integer.parseInt(value));
                    saveLobby(at);
                    msg(p, "<green>Titik tunggu disimpan.");
                }
                case "lantai", "border" -> {
                    if (!value.equals("on") && !value.equals("off")) {
                        msg(p, "<gray>/zevent tunggu " + action + " [on|off]");
                        return;
                    }
                    set(action.equals("lantai") ? "lobby-floor" : "lobby-border", value.equals("on"));
                    applyLobby();
                    msg(p, "<green>" + action + ": " + value);
                }
                default -> msg(p, "<gray>/zevent tunggu [preview|set|lantai|border]");
            }
        } catch (NumberFormatException ex) {
            msg(p, "<red>Angka tidak valid.");
        }
    }

    private void lobbyMenu(Player p) {
        if (!admin(p)) return;
        List<ActionButton> buttons = new ArrayList<>();
        for (int step : new int[] {-2, 2}) {
            buttons.add(button("Ukuran " + lobbySize() + " (" + (step > 0 ? "+" : "") + step + ")", (v, a) -> {
                if (!admin(p)) return;
                set("lobby-size", Math.max(5, Math.min(101, lobbySize() + step)));
                applyLobby();
                lobbyMenu(p);
            }));
        }
        buttons.add(button("<aqua>👁 Pratinjau 15 detik", (v, a) -> {
            if (admin(p)) preview(p, lobbySize());
        }));
        buttons.add(button("<green>⌖ Simpan di sini", (v, a) -> {
            lobbyCommand(p, new String[] {"tunggu", "set"});
            lobbyMenu(p);
        }));
        buttons.add(toggle(p, "lobby-floor", "Lantai bedrock", () -> lobbyMenu(p)));
        buttons.add(toggle(p, "lobby-border", "Border tunggu", () -> {
            applyLobby();
            lobbyMenu(p);
        }));
        buttons.add(button("<gray>← Kembali", (v, a) -> uhcMenu(p)));
        menu(p, "<aqua><bold>TITIK TUNGGU", buttons, 2);
    }

    private void setArena(Player p, String type, String name) {
        if (mainWorld(p.getWorld())) {
            msg(p, "<red>Lokasi event tidak boleh di world utama.");
        } else if (type.equals("purge") && (purgeRunning || purgeCountdown != null)) {
            msg(p, "<red>Stop event dulu.");
        } else {
            if (type.equals("uhc") && !running && countdown == null) saveLobby(p.getLocation());
            else if (type.equals("purge")) saveLobby(p.getLocation(), "purge");
            else set("arena-" + type, p.getLocation());
            msg(p, "<green>Lokasi event " + name + " disimpan.");
        }
    }

    // ---------- Menu ----------

    boolean busy(World w) {
        return countdown != null || purgeCountdown != null
            || (running && w.equals(world)) || (purgeRunning && w.equals(purgeWorld));
    }

    void creditKill(UUID id, boolean purge) {
        (purge ? purgeKills : kills).merge(id, 1, Integer::sum);
    }

    private void memberMenu(Player p) {
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button(on("open-uhc") ? "<green>⚔ Speed UHC (Gabung)" : "<gray>🔒 Speed UHC (Tutup)", (v, a) -> join(p, "uhc")));
        buttons.add(button(on("open-purge") ? "<red>☠ The Purge (Gabung)" : "<gray>🔒 The Purge (Tutup)", (v, a) -> {
            if (on("open-purge")) extras.purgeChoice(p);
            else join(p, "purge");
        }));
        if (bedwars.enabled()) {
            buttons.add(button("<yellow>🛏 Bed Wars", (v, a) -> bedwars.playerMenu(p)));
        }
        if (hasSession(p)) {
            buttons.add(button("<yellow>⏏ Keluar event", (v, a) -> leave(p)));
        }
        buttons.add(button("<gold>🏆 Top pemain", (v, a) -> extras.top(p)));
        menu(p, "<gradient:#00e5ff:#b388ff><bold>EVENT ZUYA", buttons, 1);
    }

    void adminMenu(Player p) {
        if (!admin(p)) return;
        menu(p, "<gradient:#00e5ff:#b388ff><bold>ADMIN EVENT", List.of(
            button("<green>⚔ Speed UHC", (v, a) -> uhcMenu(p)),
            button("<red>☠ The Purge", (v, a) -> purgeMenu(p)),
            button("<yellow>🛏 Bed Wars: " + (bedwars.enabled() ? "<green>ON" : "<red>OFF"), (v, a) -> bedwars.adminMenu(p)),
            button("<aqua>👥 Kelola player", (v, a) -> playerList(p, "PILIH PLAYER",
                new ArrayList<>(Bukkit.getOnlinePlayers()), t -> playerMenu(p, t), () -> adminMenu(p))),
            button("<light_purple>✨ Fitur ekstra", (v, a) -> extras.menu(p)),
            toggle(p, "world-kill-animasi", "Animasi kill (world biasa)", () -> adminMenu(p)),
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
            button(running || countdown != null ? "<red>■ Stop event" : "<green>▶ Mulai event", (v, a) -> {
                if (!admin(p)) return;
                if (running || countdown != null) stop(); else start(p);
            }),
            toggle(p, "open-uhc", "Pendaftaran", () -> uhcMenu(p)),
            button("<yellow>✦ Fitur ON/OFF", (v, a) -> featureMenu(p)),
            button("<aqua>☰ Info pendaftaran", (v, a) -> openList(p, "uhc", 0)),
            button("<gold>🎁 Lootdrop", (v, a) -> lootMenu(p)),
            button("<aqua>⌂ Titik tunggu", (v, a) -> lobbyMenu(p)),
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

    private void featureMenu(Player p) {
        if (!admin(p)) return;
        Runnable self = () -> featureMenu(p);
        menu(p, "<yellow><bold>FITUR SPEED UHC", List.of(
            toggle(p, "veinmine", "Veinmine", self),
            toggle(p, "timber", "Timber", self),
            toggle(p, "masak", "Auto masak", self),
            toggle(p, "kit", "Kit awal", self),
            toggle(p, "head", "Golden Head", self),
            toggle(p, "kill", "Hitung kill", self),
            toggle(p, "deathmatch", "Deathmatch", self),
            toggle(p, "animasi", "Animasi", self),
            toggle(p, "kill-animasi", "Animasi kill", self),
            button("<gray>← Kembali", (v, a) -> uhcMenu(p))
        ), 2);
    }

    private void purgeMenu(Player p) {
        if (!admin(p)) return;
        menu(p, "<red><bold>THE PURGE", List.of(
            button(purgeRunning || purgeCountdown != null ? "<red>■ Stop event" : "<green>▶ Mulai event", (v, a) -> {
                if (!admin(p)) return;
                if (purgeRunning || purgeCountdown != null) stopPurge(); else startPurge(p);
            }),
            button("<aqua>☰ Info pendaftaran", (v, a) -> openList(p, "purge", 0)),
            button("<yellow>⚙ Border & waktu", (v, a) -> purgeSettings(p)),
            button(on("open-purge") ? "Pendaftaran: <green>ON <gray>(" + purgeKitName() + ")" : "Pendaftaran: <red>OFF", (v, a) -> {
                if (!admin(p)) return;
                if (on("open-purge")) {
                    setOpen(p, "purge", false);
                    purgeMenu(p);
                } else kitMenu(p);
            }),
            button("<gold>⚒ Edit kit Mace", (v, a) -> kitEditor(p, "mace")),
            button("<aqua>⚔ Edit kit Sword", (v, a) -> kitEditor(p, "sword")),
            button("<yellow>✦ Fitur ON/OFF", (v, a) -> purgeFeatureMenu(p)),
            button("<gold>🎁 Lootdrop", (v, a) -> lootMenu(p)),
            button("<gold>★ Set pemenang", (v, a) -> {
                if (!admin(p)) return;
                List<Player> list = new ArrayList<>(Bukkit.getOnlinePlayers());
                list.removeIf(t -> !purgeParticipant(t));
                if (!purgeRunning || list.isEmpty()) msg(p, "<red>Event belum berjalan atau tidak ada peserta.");
                else playerList(p, "SET PEMENANG", list, t -> setWinner(p, t), () -> purgeMenu(p));
            }),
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

    private void purgeFeatureMenu(Player p) {
        if (!admin(p)) return;
        Runnable self = () -> purgeFeatureMenu(p);
        menu(p, "<yellow><bold>FITUR THE PURGE", List.of(
            toggle(p, "purge-veinmine", "Veinmine", self),
            toggle(p, "purge-timber", "Timber", self),
            toggle(p, "purge-masak", "Auto masak", self),
            toggle(p, "purge-head", "Golden Head", self),
            toggle(p, "purge-kill", "Hitung kill", self),
            toggle(p, "purge-airdrop", "Lootdrop otomatis", self),
            toggle(p, "purge-animasi", "Animasi", self),
            toggle(p, "purge-kill-animasi", "Animasi kill", self),
            button("<gray>← Kembali", (v, a) -> purgeMenu(p))
        ), 2);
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
            {"sword-enchant", "Enchant sword (nama:level)"}, {"border-size", "Lebar border saat mulai (kosong = 500)"},
            {"border-damage", "Damage luar border (kosong = 1)"},
            {"border-warning", "Jarak merah border (kosong = 10)"},
            {"purge-title", "Judul scoreboard The Purge"},
            {"shrink-start", "Border mulai menyusut (menit ke)"},
            {"shrink-per-minute", "Susut radius per menit (blok)"}, {"min-radius", "Radius paling kecil"},
            {"airdrop-minutes", "Lootdrop tiap berapa menit (kosong = 5)"},
            {"deathmatch-minutes", "Deathmatch menit ke (kosong = 20)"}};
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

    boolean hasSession(Player p) {
        return sessions.isConfigurationSection(p.getUniqueId().toString());
    }

    boolean saveSession(Player p) {
        p.closeInventory();
        String path = p.getUniqueId() + ".";
        sessions.set(path + "location", p.getLocation());
        sessions.set(path + "items", Arrays.asList(p.getInventory().getContents()));
        sessions.set(path + "level", p.getLevel());
        sessions.set(path + "exp", (double) p.getExp());
        sessions.set(path + "health", p.getHealth());
        saveHearts(p, path);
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

    void clear(Player p) {
        p.setItemOnCursor(null);
        p.getInventory().clear();
        p.setLevel(0);
        p.setExp(0);
        p.setFoodLevel(20);
        for (PotionEffect effect : p.getActivePotionEffects()) p.removePotionEffect(effect.getType());
        eventHearts(p);
        p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
    }

    // ---------- Hati (lifesteal tidak ikut ke event) ----------

    // Modifier dari plugin lain; bawaan Minecraft (mis. Health Boost) dan dari item tidak disentuh
    private List<AttributeModifier> pluginHearts(Player p) {
        Set<NamespacedKey> fromItems = new HashSet<>();
        for (ItemStack item : p.getInventory().getContents()) {
            if (item == null || !item.hasItemMeta()) continue;
            var modifiers = item.getItemMeta().getAttributeModifiers();
            if (modifiers != null) modifiers.get(Attribute.MAX_HEALTH).forEach(m -> fromItems.add(m.getKey()));
        }
        List<AttributeModifier> found = new ArrayList<>();
        for (AttributeModifier m : p.getAttribute(Attribute.MAX_HEALTH).getModifiers()) {
            if (!m.getKey().getNamespace().equals("minecraft") && !fromItems.contains(m.getKey())) found.add(m);
        }
        return found;
    }

    private void saveHearts(Player p, String path) {
        sessions.set(path + "hearts-base", p.getAttribute(Attribute.MAX_HEALTH).getBaseValue());
        sessions.set(path + "hearts-modifiers", pluginHearts(p));
    }

    // Selama event semua pemain 10 hati
    private void eventHearts(Player p) {
        var health = p.getAttribute(Attribute.MAX_HEALTH);
        pluginHearts(p).forEach(health::removeModifier);
        if (health.getBaseValue() != 20) health.setBaseValue(20);
    }

    private void restoreHearts(Player p, String path) {
        if (!sessions.contains(path + "hearts-base")) return;
        var health = p.getAttribute(Attribute.MAX_HEALTH);
        pluginHearts(p).forEach(health::removeModifier);
        health.setBaseValue(sessions.getDouble(path + "hearts-base", 20));
        for (Object o : sessions.getList(path + "hearts-modifiers", List.of())) {
            if (o instanceof AttributeModifier m && health.getModifiers().stream()
                    .noneMatch(old -> old.getKey().equals(m.getKey()))) health.addModifier(m);
        }
    }

    void restore(Player p) {
        if (!hasSession(p) || p.isDead()) return;
        UUID id = p.getUniqueId();
        String path = id + ".";
        Location back = sessions.getLocation(path + "location");
        if (back == null || !back.isWorldLoaded()) back = Bukkit.getWorlds().get(0).getSpawnLocation();

        spectators.remove(id);
        purgeSpectators.remove(id);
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
        var swing = p.getAttribute(Attribute.ATTACK_SPEED); // Bed Wars: kembalikan cooldown normal
        if (swing.getBaseValue() == 1024) swing.setBaseValue(4);
        List<?> items = sessions.getList(path + "items", List.of());
        p.getInventory().setContents(items.stream().map(o -> (ItemStack) o).toArray(ItemStack[]::new));
        p.setLevel(sessions.getInt(path + "level"));
        p.setExp((float) sessions.getDouble(path + "exp"));
        p.setFoodLevel(sessions.getInt(path + "food", 20));
        p.setGameMode(GameMode.valueOf(sessions.getString(path + "mode", "SURVIVAL")));
        for (Object o : sessions.getList(path + "effects", List.of())) {
            if (o instanceof PotionEffect effect) p.addPotionEffect(effect);
        }
        restoreHearts(p, path);
        double max = p.getAttribute(Attribute.MAX_HEALTH).getValue();
        p.setHealth(Math.max(1, Math.min(max, sessions.getDouble(path + "health", max))));
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        p.saveData();
        sessions.set(id.toString(), null);
        saveSessions();
        msg(p, "<green>Barang survival kamu sudah dikembalikan.");
    }

    // ---------- Jalannya event ----------

    void join(Player p, String type) {
        join(p, type, null);
    }

    private void join(Player p, String type, String kit) {
        if (bedwars.playing(p)) {
            msg(p, "<red>Keluar dulu dari Bed Wars (/bedwars leave).");
            return;
        }
        Location arena = getConfig().getLocation("arena-" + type);
        if (type.equals("purge")) kit = purgeKitName();
        if ((type.equals("uhc") ? kickedUhc : kickedPurge).contains(p.getUniqueId())) {
            msg(p, "<red>kamu di kick dari event ini tunggu event selanjutnya");
        } else if (!on("open-" + type) || (running && type.equals("uhc"))
                || (type.equals("purge") && (purgeRunning || purgeCountdown != null))) {
            msg(p, "<red>Event sedang ditutup.");
        } else if (arena == null || !arena.isWorldLoaded()) {
            msg(p, "<red>Lokasi event belum diatur admin.");
        } else if (alive.contains(p.getUniqueId()) || purgeAlive.contains(p.getUniqueId()) || p.isDead()) {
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
            if (type.equals("uhc")) applyLobby(); else applyPurgeLobby();
            p.setGameMode(GameMode.SURVIVAL);
            UUID id = p.getUniqueId();
            // Pindah event: hapus jejak di event lain supaya tidak ikut dipulangkan
            spectators.remove(id);
            purgeSpectators.remove(id);
            if (type.equals("uhc")) {
                registered.add(id);
                purgeKit.remove(id);
            } else {
                registered.remove(id);
                purgeKit.put(id, kit);
                giveKit(p, kit);
            }
            msg(p, "<green>Kamu masuk event. Barang survival disimpan.");
        }
    }

    private void start(Player admin) {
        if (running || countdown != null || !admin(admin)) return;
        Location spot = getConfig().getLocation("arena-uhc");
        if (spot == null || !spot.isWorldLoaded()) {
            msg(admin, "<red>Set lokasi event Speed UHC dulu.");
            return;
        }
        if (Bukkit.getOnlinePlayers().stream().noneMatch(p -> registered.contains(p.getUniqueId()) && hasSession(p))) {
            msg(admin, "<red>Belum ada yang gabung lewat /event.");
            return;
        }
        int[] left = {10};
        extras.intro(false, spot, Bukkit.getOnlinePlayers().stream()
            .filter(p -> registered.contains(p.getUniqueId()) && hasSession(p)).map(p -> (Player) p).toList());
        countdown = getServer().getScheduler().runTaskTimer(this, () -> {
            if (left[0] == 0) {
                countdown.cancel();
                countdown = null;
                extras.endIntro(false);
                begin(admin);
                return;
            }
            float pitch = left[0] > 3 ? 1f : 1.8f - 0.2f * left[0];
            for (Player p : spot.getWorld().getPlayers()) {
                p.showTitle(Title.title(mm("<yellow><bold>" + left[0]), mm("<gray>Event segera dimulai")));
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, pitch);
            }
            left[0]--;
        }, 0L, 20L);
    }

    private void begin(Player admin) {
        if (running) return;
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
        kills.clear();
        elapsed = 0;
        total = players.size();
        world = arena.getWorld();
        WorldBorder border = world.getWorldBorder();
        oldCenter = border.getCenter();
        oldSize = border.getSize();
        int radius = (int) Math.max(50, number("border-size", 500)) / 2;
        oldWarning = border.getWarningDistance();
        oldDamage = border.getDamageAmount();
        oldBuffer = border.getDamageBuffer();
        border.setCenter(arena);
        border.setSize(radius * 2.0);
        border.setWarningDistance((int) Math.max(0, number("border-warning", 10)));
        border.setDamageBuffer(0);
        border.setDamageAmount(Math.max(0, number("border-damage", 1)));
        shrinking = false;

        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (Player p : players) {
            alive.add(p.getUniqueId());
            clear(p);
            p.setGameMode(GameMode.SURVIVAL);
            if (on("kit")) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 60 * 20, 1));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60 * 20, 0));
            }
        }
        extras.begin(false, players, arena);
        registered.clear();
        set("open-uhc", false);
        announce(world, mm("<gold><bold>Speed UHC dimulai! <gray>Cari resource dulu."));
        for (Player p : players) {
            title(p, "<gold><bold>MULAI!", "<gray>Cari resource dulu!", Sound.EVENT_RAID_HORN);
        }
    }

    private void stop() {
        if (running || countdown != null) kickedUhc.clear();
        if (countdown != null) {
            countdown.cancel();
            countdown = null;
            extras.endIntro(false);
        }
        if (!running) return;
        cancelDying(false);
        running = false;
        if (endTask != null) endTask.cancel();
        removeSupply(world);
        world.getWorldBorder().setCenter(oldCenter);
        world.getWorldBorder().setSize(oldSize);
        world.getWorldBorder().setWarningDistance(oldWarning);
        world.getWorldBorder().setDamageAmount(oldDamage);
        world.getWorldBorder().setDamageBuffer(oldBuffer);
        List<UUID> players = new ArrayList<>(alive);
        alive.clear();
        players.addAll(spectators);
        spectators.clear();
        for (UUID id : players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) restore(p);
        }
        for (Player p : world.getPlayers()) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        applyLobby();
        extras.end(false);
    }

    private void tick() {
        if (purgeRunning) tickPurge();
        else waitingBoard("purge", "<red><bold>THE PURGE");
        if (!running) {
            waitingBoard("uhc", "<gold><bold>SPEED UHC");
            return;
        }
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
        double perSecond = Math.max(0, number("shrink-per-minute", 40)) * 2 / 60.0;
        if (!shrinking && elapsed >= shrinkAt && border.getSize() > min && perSecond > 0) {
            shrinking = true;
            // Satu perintah berdurasi supaya border bergerak halus
            border.setSize(min, Math.max(1L, (long) ((border.getSize() - min) / perSecond)));
        }

        long every = Math.max(60, (long) (number("airdrop-minutes", 5) * 60));
        if (on("airdrop") && elapsed > 0 && elapsed % every == 0) autoLoot(world);
        if (on("deathmatch") && elapsed == (long) (number("deathmatch-minutes", 20) * 60)) deathmatch();

        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj = board.registerNewObjective("uhc", Criteria.DUMMY, mm(text("uhc-title")));
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        obj.numberFormat(NumberFormat.blank());
        line(obj, "a", 4, "<gray>Waktu: <white>" + time(elapsed));
        line(obj, "b", 3, left > 0 ? "<yellow>PvP: <white>" + time(left) : "<red><bold>PvP ON");
        line(obj, "c", 2, "<aqua>Radius border: <white>" + Math.round(border.getSize() / 2));
        line(obj, "d", 1, "<green>Hidup: <white>" + alive.size());
        if (on("kill")) line(obj, "e", 0, "<gold>Top kill: <white>" + topKill(kills));
        for (Player p : world.getPlayers()) extras.board(false, p, board);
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
        if (!alive.remove(p.getUniqueId()) || !running || finished || total < 2 || !extras.lastTeam(false, alive)) return;
        // Hening sejenak sebelum pemenang diumumkan
        finished = true;
        UUID last = alive.isEmpty() ? null : alive.iterator().next();
        getServer().getScheduler().runTaskLater(this, () -> {
            if (running && finished) declareWinner(last);
        }, 100L);
    }

    private void declareWinner(UUID id) {
        finished = true;
        String winner = id == null ? "-" : Bukkit.getOfflinePlayer(id).getName();
        announce(world, mm("<gold><bold>Pemenang Speed UHC: <white>" + winner));
        if (on("kill")) announce(world, mm("<gold>Top kill: <white>" + topKill(kills)));
        if (!extras.win(false, world, id) && id != null) celebrate(Bukkit.getPlayer(id));
        endTask = getServer().getScheduler().runTaskLater(this, this::stop, extras.endDelay());
    }

    private String topKill(Map<UUID, Integer> map) {
        return map.entrySet().stream().max(Map.Entry.comparingByValue())
            .map(k -> Bukkit.getOfflinePlayer(k.getKey()).getName() + " (" + k.getValue() + ")")
            .orElse("-");
    }

    private boolean participant(Player p) {
        return alive.contains(p.getUniqueId()) || spectators.contains(p.getUniqueId());
    }

    private void setWinner(Player admin, Player target) {
        if (!admin(admin)) return;
        if (purgeRunning && purgeParticipant(target)) {
            if (purgeFinished) msg(admin, "<red>Sudah ada pemenang.");
            else declarePurgeWinner(target.getUniqueId());
        } else if (!running || finished) msg(admin, "<red>Event belum berjalan atau sudah ada pemenang.");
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

    boolean inEvent(Player p) {
        return running && alive.contains(p.getUniqueId());
    }

    // Proteksi berlaku untuk peserta dan siapa pun di world arena, kecuali yang sedang bertanding
    private boolean locked(Player p, String key) {
        if (bedwars.playing(p)) return false; // diatur BedWars
        if (inEvent(p) || !(hasSession(p) || eventWorld(p.getWorld()))) return false;
        // Petarung Purge boleh pukul, taruh dan pakai block; hancurkan ikut pengaturan
        if (inPurge(p) && !key.equals("allow-break")) return false;
        boolean staff = admin(p) || p.hasPermission("zuyaevent.staff");
        return !on(staff ? "staff-" + key : key);
    }

    private boolean eventWorld(World w) {
        if (bedwars.isArena(w)) return true;
        for (String key : List.of("arena-uhc", "arena-purge")) {
            Location l = getConfig().getLocation(key);
            if (l != null && l.isWorldLoaded() && w.equals(l.getWorld())) return true;
        }
        return false;
    }

    // ---------- Menonton animasi sebelum mati ----------

    boolean dying(Player p) {
        return dying.containsKey(p.getUniqueId());
    }

    // Ledakan respawn anchor tidak membawa nama pelaku, jadi dicatat saat dipakai
    private Player anchorUser;
    private Location anchorAt;
    private long anchorTime;

    @EventHandler
    public void onAnchorUse(org.bukkit.event.player.PlayerInteractEvent e) {
        if (e.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null
                || e.getClickedBlock().getType() != Material.RESPAWN_ANCHOR) return;
        anchorUser = e.getPlayer();
        anchorAt = e.getClickedBlock().getLocation();
        anchorTime = System.currentTimeMillis();
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player victim) || dying(victim)
                || e.getFinalDamage() < victim.getHealth()) return;
        boolean anchor = e.getDamageSource().getDamageType() == org.bukkit.damage.DamageType.BAD_RESPAWN_POINT
            && anchorUser != null && System.currentTimeMillis() - anchorTime < 500
            && anchorAt.getWorld().equals(victim.getWorld()) && anchorAt.distanceSquared(victim.getLocation()) < 144;
        org.bukkit.entity.Entity by = anchor ? anchorUser : e.getDamageSource().getCausingEntity();
        if (!(by instanceof Player killer) || killer == victim) return;
        boolean uhc = inEvent(victim) && inEvent(killer) && on("kill-animasi");
        boolean purge = inPurge(victim) && inPurge(killer) && on("purge-kill-animasi");
        var inv = victim.getInventory();
        // Item Fist memunculkan animasi di world mana pun
        boolean fist = e.getDamageSource().getDirectEntity() == killer
            && killAnim.isFist(killer.getInventory().getItemInMainHand());
        boolean world = on("world-kill-animasi") && !eventWorld(victim.getWorld())
            && !hasSession(victim) && !hasSession(killer);
        if (!(uhc || purge || fist || world) || inv.getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || inv.getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) return;
        e.setCancelled(true);
        int length = killAnim.play(victim, killer, e.getDamageSource().getDirectEntity(), anchor);

        UUID id = victim.getUniqueId();
        Location at = victim.getLocation();
        Location focus = at.clone().add(0, 1.1, 0);
        double from = Math.toRadians(at.getYaw() + 90) - Math.PI / 3;
        victim.closeInventory();
        GameMode mode = victim.getGameMode();
        victim.setGameMode(GameMode.SPECTATOR);
        victim.setPlayerTime(18000, false);
        PotionEffect before = victim.getPotionEffect(PotionEffectType.RESISTANCE);
        if (before != null) oldResistance.put(id, before);
        victim.removePotionEffect(PotionEffectType.RESISTANCE);
        victim.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, length + 40, 98, false, false, false));
        int[] tick = {0};
        BukkitTask task = getServer().getScheduler().runTaskTimer(this, () -> {
            Player p = Bukkit.getPlayer(id);
            int t = tick[0]++;
            if (p == null) return;
            if (t >= length) {
                finishDeath(p);
                return;
            }
            // Jauh dan tinggi saat panggung tumbuh, dekat saat serangan, mundur saat pecah
            // Satu gerakan mengalir: turun mendekat, mengitari, lalu mundur
            // Animasi panjang (sword) mundur lebih jauh supaya semua pedang kelihatan
            double in = Lens.ease(t / 34.0), out = Lens.ease((t - (length > 102 ? 110 : 66)) / 36.0);
            double distance = 8.5 - 4.2 * in + (length > 102 ? 4.5 : 2.4) * out;
            double height = 3.2 - 1.8 * in + 1.1 * out;
            double zoom = killAnim.zoom(id);
            distance *= zoom;
            height = 1.2 + (height - 1.2) * zoom;
            Location eye = killAnim.firstPerson(id);
            if (eye == null) eye = KillAnim.camera(focus.clone().add(0, killAnim.lift(id), 0),
                from + Math.PI * 2 / 3 * Lens.ease(t / (double) length), distance, height);
            lens.look(p, eye);
        }, 0L, 1L);
        dying.put(id, new Dying(killer.getUniqueId(), at, mode, task));
    }

    // Totem pecah karena pemain: arwah korban naik
    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR, ignoreCancelled = true)
    public void onTotem(org.bukkit.event.entity.EntityResurrectEvent e) {
        if (!(e.getEntity() instanceof Player victim) || victim.getLastDamageCause() == null
                || !(victim.getLastDamageCause().getDamageSource().getCausingEntity() instanceof Player killer)
                || killer == victim) return;
        boolean uhc = inEvent(victim) && inEvent(killer) && on("kill-animasi");
        boolean purge = inPurge(victim) && inPurge(killer) && on("purge-kill-animasi");
        boolean world = on("world-kill-animasi") && !eventWorld(victim.getWorld())
            && !hasSession(victim) && !hasSession(killer);
        if (uhc || purge || world) killAnim.ghost(victim);
    }

    private void dropRig(Player p) {
        p.removePotionEffect(PotionEffectType.BLINDNESS);
        p.resetPlayerTime();
        p.removePotionEffect(PotionEffectType.RESISTANCE);
        PotionEffect before = oldResistance.remove(p.getUniqueId());
        if (before != null) p.addPotionEffect(before);
        lens.release(p.getUniqueId(), p);
    }

    private void finishDeath(Player p) {
        Dying d = dying.remove(p.getUniqueId());
        if (d == null) return;
        d.task().cancel();
        dropRig(p);
        p.teleport(d.at());
        p.setGameMode(d.mode());
        p.setKiller(Bukkit.getPlayer(d.killer()));
        finishingKiller = d.killer();
        p.setHealth(0);
        finishingKiller = null;
    }

    // Event dihentikan: korban tidak jadi dimatikan
    private void cancelDying(boolean purge) {
        for (UUID id : new ArrayList<>(dying.keySet())) {
            if (!(purge ? purgeAlive : alive).contains(id)) continue;
            Dying d = dying.remove(id);
            d.task().cancel();
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                dropRig(p);
                p.teleport(d.at());
                p.setGameMode(GameMode.SURVIVAL);
            }
        }
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onDyingQuit(PlayerQuitEvent e) {
        finishDeath(e.getPlayer());
    }

    // ---------- Listener proteksi ----------

    @EventHandler
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)
                || !(e.getDamageSource().getCausingEntity() instanceof Player attacker)
                || attacker.equals(victim)) return;
        if (inEvent(attacker) || inEvent(victim)) {
            if (elapsed < pvpSeconds()) e.setCancelled(true);
        } else if (inPurge(attacker) || inPurge(victim)) {
            if (!(inPurge(attacker) && inPurge(victim))) e.setCancelled(true);
        } else if (locked(attacker, "allow-hit")) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (inPurge(e.getPlayer()) && (e.getBlock().getType() == Material.TRIPWIRE
                || veinGroup(e.getPlayer(), e.getBlock().getType()) != null)) return;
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
        boolean deadSpectator = (spectators.contains(p.getUniqueId())
            || purgeSpectators.contains(p.getUniqueId())) && !p.isDead();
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
            leave(p);
        });
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        World w = e.getEntity().getWorld();
        if (finishingKiller != null) {
            e.deathMessage(mm("<red>" + e.getEntity().getName() + " <gray>dibunuh oleh <white>"
                + Bukkit.getOfflinePlayer(finishingKiller).getName()));
            finishingKiller = null;
        } else {
            // Yang lebih dulu kalah harus tercatat mati lebih dulu
            for (UUID id : new ArrayList<>(dying.keySet())) {
                Player other = Bukkit.getPlayer(id);
                if (other != null && other != e.getEntity()) finishDeath(other);
            }
        }
        Component death = e.deathMessage();
        if (death != null && eventWorld(w)) {
            e.deathMessage(null);
            announce(w, death);
        }
        Player killer = e.getEntity().getKiller();
        if (inEvent(e.getEntity()) && killer != null && killer != e.getEntity() && inEvent(killer)) {
            kills.merge(killer.getUniqueId(), 1, Integer::sum);
        }
        if (inPurge(e.getEntity()) && killer != null && killer != e.getEntity() && inPurge(killer)) {
            purgeKills.merge(killer.getUniqueId(), 1, Integer::sum);
        }
        if (feature(e.getEntity(), "head")) e.getDrops().add(goldenHead(e.getEntity()));
        if (inEvent(e.getEntity())) {
            spectators.add(e.getEntity().getUniqueId());
            if (on("animasi")) w.strikeLightningEffect(e.getEntity().getLocation());
        }
        if (inPurge(e.getEntity())) {
            purgeSpectators.add(e.getEntity().getUniqueId());
            if (on("purge-animasi")) w.strikeLightningEffect(e.getEntity().getLocation());
        }
        eliminate(e.getEntity());
        eliminatePurge(e.getEntity());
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
        if (!hasSession(p) || bedwars.playing(p)) return;
        Location arena = getConfig().getLocation("arena-uhc");
        if (running && spectators.contains(p.getUniqueId()) && arena != null && arena.isWorldLoaded()) {
            e.setRespawnLocation(arena);
            getServer().getScheduler().runTask(this, () -> {
                if (spectators.contains(p.getUniqueId())) p.setGameMode(GameMode.SPECTATOR);
            });
        } else if (purgeRunning && purgeSpectators.contains(p.getUniqueId()) && purgeWorld != null) {
            e.setRespawnLocation(getConfig().getLocation("arena-purge"));
            getServer().getScheduler().runTask(this, () -> {
                if (purgeSpectators.contains(p.getUniqueId())) p.setGameMode(GameMode.SPECTATOR);
            });
        } else {
            getServer().getScheduler().runTask(this, () -> restore(p));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        registered.remove(e.getPlayer().getUniqueId());
        purgeKit.remove(e.getPlayer().getUniqueId());
        eliminate(e.getPlayer());
        eliminatePurge(e.getPlayer());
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
        boolean uhc = inEvent(e.getPlayer());
        if (!uhc && !(inPurge(e.getPlayer()) && on("purge-masak"))) return;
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
        if (uhc && Tag.LEAVES.isTagged(e.getBlockState().getType())) {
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
        if (!fighting(p) || veinMining.contains(p.getUniqueId())) return;
        Block first = e.getBlock();
        Object ore = veinGroup(p, first.getType());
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
                        if (found.size() < 64 && ore.equals(veinGroup(p, next.getType())) && found.add(next)) {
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
                if (!p.isOnline() || p.isDead() || !fighting(p)) break;
                if (!ore.equals(veinGroup(p, b.getType()))) continue;
                if (b.getDrops(p.getInventory().getItemInMainHand()).isEmpty()) break;
                if (feature(p, "animasi")) b.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, b.getLocation().add(0.5, 0.5, 0.5), 8, 0.3, 0.3, 0.3);
                p.breakBlock(b);
            }
        } finally {
            veinMining.remove(p.getUniqueId());
        }
    }

    private Object veinGroup(Player p, Material m) {
        if (Tag.LOGS.isTagged(m)) return feature(p, "timber") ? m : null;
        return feature(p, "veinmine") ? oreGroup(m) : null;
    }

    boolean fighting(Player p) {
        return inEvent(p) || inPurge(p);
    }

    private boolean feature(Player p, String key) {
        return inEvent(p) ? on(key) : inPurge(p) && on("purge-" + key);
    }

    private static Object oreGroup(Material m) {
        for (Tag<Material> tag : List.of(Tag.COAL_ORES, Tag.IRON_ORES, Tag.COPPER_ORES, Tag.GOLD_ORES,
                Tag.REDSTONE_ORES, Tag.LAPIS_ORES, Tag.DIAMOND_ORES, Tag.EMERALD_ORES)) {
            if (tag.isTagged(m)) return tag;
        }
        return m == Material.NETHER_QUARTZ_ORE || m == Material.ANCIENT_DEBRIS ? m : null;
    }

    // ---------- Golden Head ----------

    private ItemStack goldenHead(Player victim) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        head.editMeta(org.bukkit.inventory.meta.SkullMeta.class, meta -> {
            meta.setOwningPlayer(victim);
            meta.displayName(mm("<gold>Golden Head <gray>(klik kanan)"));
            meta.getPersistentDataContainer().set(new org.bukkit.NamespacedKey(this, "head"),
                org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        });
        return head;
    }

    @EventHandler
    public void onHead(org.bukkit.event.player.PlayerInteractEvent e) {
        ItemStack item = e.getItem();
        if (item == null || !e.getAction().isRightClick() || !item.hasItemMeta()
                || !item.getItemMeta().getPersistentDataContainer().has(new org.bukkit.NamespacedKey(this, "head"))) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!fighting(p)) return;
        item.setAmount(item.getAmount() - 1);
        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 5 * 20, 2));
        p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 120 * 20, 0));
    }

    // ---------- Airdrop dan deathmatch ----------

    private int chance(String tier) {
        int fallback = tier.equals("common") ? 100 : tier.equals("rare") ? 40 : 15;
        return (int) Math.max(0, Math.min(100, number("loot-" + tier + "-chance", fallback)));
    }

    // Admin tidak pernah jatuh otomatis
    private void autoLoot(World target) {
        for (String tier : List.of("common", "rare", "epic")) {
            if (ThreadLocalRandom.current().nextInt(100) < chance(tier)) dropLoot(tier, target);
        }
    }

    private ItemStack[] loot(String tier) {
        return switch (tier) {
            case "common" -> new ItemStack[] {new ItemStack(Material.IRON_INGOT, 8),
                new ItemStack(Material.ARROW, 16), new ItemStack(Material.COOKED_BEEF, 8),
                new ItemStack(Material.APPLE, 3)};
            case "rare" -> new ItemStack[] {new ItemStack(Material.DIAMOND, 4),
                new ItemStack(Material.GOLDEN_APPLE, 2), new ItemStack(Material.BOW),
                new ItemStack(Material.ARROW, 24)};
            case "epic" -> new ItemStack[] {new ItemStack(Material.DIAMOND, 10),
                new ItemStack(Material.GOLDEN_APPLE, 4), new ItemStack(Material.ENDER_PEARL, 3),
                new ItemStack(Material.DIAMOND_CHESTPLATE)};
            default -> new ItemStack[] {new ItemStack(Material.NETHERITE_SWORD),
                new ItemStack(Material.NETHERITE_CHESTPLATE), new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 2),
                new ItemStack(Material.TOTEM_OF_UNDYING), new ItemStack(Material.ENDER_PEARL, 8)};
        };
    }

    private static String color(String tier) {
        return switch (tier) {
            case "common" -> "<white>";
            case "rare" -> "<aqua>";
            case "epic" -> "<light_purple>";
            default -> "<red>";
        };
    }

    private boolean dropLoot(String tier, World world) {
        if (world == null) return false;
        WorldBorder border = world.getWorldBorder();
        Location spot = border.getCenter();
        String[] saved = text("loot-" + tier).split(" ");
        if (saved[0].equals("random")) spot = randomSpot(border);
        else if (saved.length == 2) {
            try {
                Location chosen = new Location(world, Integer.parseInt(saved[0]), 0, Integer.parseInt(saved[1]));
                chosen.setY(spot.getY());
                spot = border.isInside(chosen) ? chosen : randomSpot(border);
            } catch (NumberFormatException ignored) {
                // koordinat rusak: pakai tengah
            }
        }
        Block block = world.getHighestBlockAt(spot.getBlockX(), spot.getBlockZ()).getRelative(0, 1, 0);
        block.setType(Material.CHEST);
        if (!(block.getState() instanceof org.bukkit.block.Chest chest)) return false;
        chest.getBlockInventory().addItem(loot(tier));
        lootChests.add(block);
        String name = color(tier) + "<bold>LOOT " + tier.toUpperCase(Locale.ROOT);
        String at = "X " + block.getX() + "  Y " + block.getY() + "  Z " + block.getZ();
        announce(world, mm(name + " <reset><white>" + at));
        for (Player p : world.getPlayers()) title(p, name, "<white>" + at, Sound.BLOCK_NOTE_BLOCK_PLING);
        return true;
    }

    private Location randomSpot(WorldBorder border) {
        int half = Math.max(1, (int) (border.getSize() / 2) - 3);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        return border.getCenter().add(r.nextInt(-half, half + 1), 0, r.nextInt(-half, half + 1));
    }

    private void lootInput(Player p, String tier) {
        if (!admin(p)) return;
        List<DialogInput> inputs = List.of(
            DialogInput.text("x", mm("X")).maxLength(10).build(),
            DialogInput.text("z", mm("Z")).maxLength(10).build());
        show(p, DialogBase.builder(mm("<gold><bold>Koordinat " + tier)).inputs(inputs).build(),
            DialogType.confirmation(
                button("<green>Simpan", (v, a) -> {
                    if (!admin(p)) return;
                    try {
                        set("loot-" + tier, Integer.parseInt(Objects.toString(v.getText("x"), "").trim()) + " "
                            + Integer.parseInt(Objects.toString(v.getText("z"), "").trim()));
                    } catch (NumberFormatException ex) {
                        msg(p, "<red>Angka tidak valid.");
                    }
                    tierMenu(p, tier);
                }),
                button("<gray>Batal", (v, a) -> tierMenu(p, tier))));
    }

    private void removeSupply(World w) {
        for (Block block : lootChests) {
            if (!block.getWorld().equals(w)) continue;
            if (block.getState() instanceof org.bukkit.block.Chest chest) {
                chest.getBlockInventory().clear();
                block.setType(Material.AIR);
            }
        }
        lootChests.removeIf(b -> b.getWorld().equals(w));
    }

    private void manualDrop(Player p, String tier) {
        if (!admin(p)) return;
        World target = purgeRunning && (!running || p.getWorld().equals(purgeWorld)) ? purgeWorld : running ? world : null;
        if (dropLoot(tier, target)) msg(p, "<green>Loot " + tier + " dijatuhkan.");
        else msg(p, "<red>Loot gagal. Event harus sedang berjalan.");
    }

    private void lootHere(Player p, String tier) {
        if (!admin(p)) return;
        Location event = getConfig().getLocation("arena-uhc");
        Location purge = getConfig().getLocation("arena-purge");
        if (!(event != null && p.getWorld().equals(event.getWorld()))
                && !(purge != null && p.getWorld().equals(purge.getWorld()))) {
            msg(p, "<red>Berdiri di world event dulu.");
            return;
        }
        set("loot-" + tier, p.getLocation().getBlockX() + " " + p.getLocation().getBlockZ());
        msg(p, "<green>Koordinat loot " + tier + " disimpan.");
    }

    private void lootCommand(Player p, String[] args) {
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        String tier = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        if (action.isEmpty()) {
            lootMenu(p);
            return;
        }
        if (!TIERS.contains(tier)) {
            msg(p, "<gray>/zevent loot [drop|set|reset|chance|mode] [common|rare|epic|admin]");
            return;
        }
        try {
            switch (action) {
                case "drop" -> manualDrop(p, tier);
                case "mode" -> {
                    String mode = args.length > 3 ? args[3].toLowerCase(Locale.ROOT) : "";
                    if (mode.equals("koor")) lootHere(p, tier);
                    else if (mode.equals("random") || mode.equals("tengah")) {
                        set("loot-" + tier, mode.equals("random") ? "random" : "");
                        msg(p, "<green>Loot " + tier + ": " + mode);
                    } else msg(p, "<gray>/zevent loot mode [jenis] [tengah|koor|random]");
                }
                case "set" -> {
                    if (args.length < 5) lootHere(p, tier);
                    else {
                        set("loot-" + tier, Integer.parseInt(args[3]) + " " + Integer.parseInt(args[4]));
                        msg(p, "<green>Koordinat loot " + tier + " disimpan.");
                    }
                }
                case "reset" -> {
                    set("loot-" + tier, "");
                    msg(p, "<green>Loot " + tier + " kembali ke tengah.");
                }
                case "chance" -> {
                    if (tier.equals("admin") || args.length < 4) {
                        msg(p, "<gray>/zevent loot chance [common|rare|epic] [0-100]");
                        return;
                    }
                    set("loot-" + tier + "-chance", Math.max(0, Math.min(100, Integer.parseInt(args[3]))));
                    msg(p, "<green>Peluang " + tier + ": " + chance(tier) + "%");
                }
                default -> msg(p, "<gray>/zevent loot [drop|set|reset|chance] [tier]");
            }
        } catch (NumberFormatException ex) {
            msg(p, "<red>Angka tidak valid.");
        }
    }

    private void lootMenu(Player p) {
        if (!admin(p)) return;
        List<ActionButton> buttons = new ArrayList<>();
        for (String tier : TIERS) {
            buttons.add(button(color(tier) + "Loot " + tier, (v, a) -> tierMenu(p, tier)));
        }
        buttons.add(toggle(p, "airdrop", "Otomatis UHC", () -> lootMenu(p)));
        buttons.add(toggle(p, "purge-airdrop", "Otomatis Purge", () -> lootMenu(p)));
        buttons.add(button("<gray>← Kembali", (v, a) -> adminMenu(p)));
        menu(p, "<gold><bold>LOOTDROP", buttons, 2);
    }

    private void tierMenu(Player p, String tier) {
        if (!admin(p)) return;
        String spot = text("loot-" + tier).isBlank() ? "tengah" : text("loot-" + tier);
        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(button("<green>▼ Jatuhkan sekarang", (v, a) -> manualDrop(p, tier)));
        buttons.add(button("<aqua>Set koordinat di sini", (v, a) -> {
            lootHere(p, tier);
            tierMenu(p, tier);
        }));
        buttons.add(button("<yellow>Koordinat: " + spot + " (reset)", (v, a) -> {
            if (!admin(p)) return;
            set("loot-" + tier, "");
            tierMenu(p, tier);
        }));
        buttons.add(button("<light_purple>Posisi random", (v, a) -> {
            if (!admin(p)) return;
            set("loot-" + tier, "random");
            tierMenu(p, tier);
        }));
        buttons.add(button("<aqua>Ketik koordinat X Z", (v, a) -> lootInput(p, tier)));
        if (!tier.equals("admin")) {
            for (int step : new int[] {-10, 10}) {
                buttons.add(button("Peluang " + chance(tier) + "% (" + (step > 0 ? "+" : "") + step + ")", (v, a) -> {
                    if (!admin(p)) return;
                    set("loot-" + tier + "-chance", Math.max(0, Math.min(100, chance(tier) + step)));
                    tierMenu(p, tier);
                }));
            }
        }
        buttons.add(button("<gray>← Kembali", (v, a) -> lootMenu(p)));
        menu(p, color(tier) + "<bold>LOOT " + tier.toUpperCase(Locale.ROOT), buttons, 2);
    }

    private void deathmatch() {
        Location center = world.getWorldBorder().getCenter();
        world.getWorldBorder().setSize(Math.min(world.getWorldBorder().getSize(), 60), 10L);
        shrinking = true;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (UUID id : alive) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || p.isDead()) continue;
            int x = center.getBlockX() + r.nextInt(-15, 16);
            int z = center.getBlockZ() + r.nextInt(-15, 16);
            p.teleportAsync(new Location(world, x + 0.5, world.getHighestBlockYAt(x, z) + 1, z + 0.5));
        }
        for (Player p : world.getPlayers()) {
            title(p, "<red><bold>DEATHMATCH!", "<gray>Semua ditarik ke tengah", Sound.ENTITY_ENDER_DRAGON_GROWL);
        }
    }

    // ---------- Auto masak ----------

    @EventHandler
    public void onMeat(org.bukkit.event.entity.EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (e.getEntity() instanceof Player || killer == null || !feature(killer, "masak")) return;
        List<ItemStack> drops = e.getDrops();
        for (int i = 0; i < drops.size(); i++) {
            Material cooked = switch (drops.get(i).getType()) {
                case BEEF -> Material.COOKED_BEEF;
                case PORKCHOP -> Material.COOKED_PORKCHOP;
                case CHICKEN -> Material.COOKED_CHICKEN;
                case MUTTON -> Material.COOKED_MUTTON;
                case RABBIT -> Material.COOKED_RABBIT;
                case COD -> Material.COOKED_COD;
                case SALMON -> Material.COOKED_SALMON;
                default -> null;
            };
            if (cooked != null) drops.set(i, new ItemStack(cooked, drops.get(i).getAmount()));
        }
    }

    // ---------- Kit The Purge ----------

    private String purgeKitName() {
        return text("purge-kit").equals("sword") ? "sword" : "mace";
    }

    private void kitMenu(Player p) {
        if (!admin(p)) return;
        menu(p, "<red><bold>BUKA PENDAFTARAN: PILIH KIT", List.of(
            button("<gold>⚒ Kit Mace", (v, a) -> choosePurgeKit(p, "mace")),
            button("<aqua>⚔ Kit Sword", (v, a) -> choosePurgeKit(p, "sword")),
            button("<gray>← Kembali", (v, a) -> purgeMenu(p))
        ), 1);
    }

    private void choosePurgeKit(Player admin, String kit) {
        if (!admin(admin)) return;
        if (purgeRunning || purgeCountdown != null) {
            msg(admin, "<red>Stop event dulu.");
            return;
        }
        set("purge-kit", kit);
        set("open-purge", true);
        for (Map.Entry<UUID, String> entry : purgeKit.entrySet()) {
            entry.setValue(kit);
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p != null) {
                p.getInventory().clear();
                giveKit(p, kit);
            }
        }
        msg(admin, "<green>Pendaftaran The Purge dibuka, kit: " + kit);
    }

    private void kitEditor(Player p, String kit) {
        if (!admin(p)) return;
        KitEditor editor = new KitEditor(kit);
        editor.inventory = Bukkit.createInventory(editor, 54, mm("Kit " + kit));
        List<?> saved = getConfig().getList("kit-" + kit, List.of());
        for (int i = 0; i < Math.min(41, saved.size()); i++) {
            if (saved.get(i) instanceof ItemStack item) editor.inventory.setItem(i, item.clone());
        }
        ItemStack filler = named(Material.GRAY_STAINED_GLASS_PANE, "<gray>Baris 5: boots, legging, chest, helm, offhand");
        for (int i = 41; i < 54; i++) editor.inventory.setItem(i, filler);
        editor.inventory.setItem(46, named(Material.HOPPER, "<aqua>Impor dari inventory"));
        editor.inventory.setItem(49, named(Material.LIME_DYE, "<green>Save"));
        editor.inventory.setItem(52, named(Material.BARRIER, "<red>Reset ke kit bawaan"));
        p.openInventory(editor.inventory);
    }

    private static ItemStack named(Material m, String name) {
        ItemStack item = new ItemStack(m);
        item.editMeta(meta -> meta.displayName(mm("<!italic>" + name)));
        return item;
    }

    private void saveKit(Player p, KitEditor editor) {
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < 41; i++) {
            ItemStack item = editor.inventory.getItem(i);
            items.add(item == null ? null : item.clone());
        }
        set("kit-" + editor.kit, items.stream().allMatch(Objects::isNull) ? null : items);
        msg(p, "<green>Kit " + editor.kit + " disimpan.");
    }

    private void kitEditorClick(InventoryClickEvent e, KitEditor editor) {
        if (!(e.getWhoClicked() instanceof Player p) || !admin(p)) {
            e.setCancelled(true);
            return;
        }
        int slot = e.getRawSlot();
        if (e.getAction() == org.bukkit.event.inventory.InventoryAction.COLLECT_TO_CURSOR) e.setCancelled(true);
        if (slot < 41 || slot >= 54) return;
        e.setCancelled(true);
        if (slot == 46) {
            ItemStack[] own = p.getInventory().getContents();
            for (int i = 0; i < 41; i++) {
                editor.inventory.setItem(i, i < own.length && own[i] != null ? own[i].clone() : null);
            }
            saveKit(p, editor);
        } else if (slot == 49) {
            saveKit(p, editor);
        } else if (slot == 52) {
            set("kit-" + editor.kit, null);
            getServer().getScheduler().runTask(this, () -> kitEditor(p, editor.kit));
        }
    }

    private static final class KitEditor implements InventoryHolder {
        private final String kit;
        private Inventory inventory;

        private KitEditor(String kit) {
            this.kit = kit;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private void giveKit(Player p, String kit) {
        var inv = p.getInventory();
        List<?> saved = getConfig().getList("kit-" + kit);
        if (saved != null && !saved.isEmpty()) {
            ItemStack[] contents = new ItemStack[41];
            for (int i = 0; i < Math.min(41, saved.size()); i++) {
                if (saved.get(i) instanceof ItemStack item) contents[i] = item.clone();
            }
            inv.setContents(contents);
            return;
        }
        boolean mace = "mace".equals(kit);
        inv.setHelmet(armor(Material.DIAMOND_HELMET));
        inv.setChestplate(armor(Material.DIAMOND_CHESTPLATE));
        inv.setLeggings(armor(Material.DIAMOND_LEGGINGS));
        inv.setBoots(armor(Material.DIAMOND_BOOTS));
        inv.setItemInOffHand(new ItemStack(Material.SHIELD));
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        sword.addEnchantment(Enchantment.SHARPNESS, 5);
        sword.addEnchantment(Enchantment.UNBREAKING, 3);
        if (mace) {
            inv.addItem(new ItemStack(Material.MACE), sword);
        } else {
            sword.addEnchantment(Enchantment.FIRE_ASPECT, 2);
            inv.addItem(sword, sword.clone());
        }
        inv.addItem(new ItemStack(Material.DIAMOND_AXE), new ItemStack(Material.GOLDEN_APPLE, 64),
            new ItemStack(Material.COOKED_BEEF, 64));
        if (mace) {
            inv.addItem(new ItemStack(Material.ENDER_PEARL, 16), new ItemStack(Material.ENDER_PEARL, 16),
                new ItemStack(Material.WIND_CHARGE, 64));
        } else {
            inv.addItem(new ItemStack(Material.BOW), new ItemStack(Material.ARROW, 32));
        }
        for (int i = 0; i < 2; i++) inv.addItem(new ItemStack(Material.WATER_BUCKET));
        for (int i = 0; i < 3; i++) inv.addItem(new ItemStack(Material.STRING, 64));
        for (PotionType type : List.of(PotionType.STRONG_STRENGTH, PotionType.STRONG_SWIFTNESS, PotionType.FIRE_RESISTANCE)) {
            for (int i = 0; i < 3; i++) {
                ItemStack potion = new ItemStack(Material.POTION);
                potion.editMeta(PotionMeta.class, m -> m.setBasePotionType(type));
                inv.addItem(potion);
            }
        }
    }

    private static ItemStack armor(Material m) {
        ItemStack item = new ItemStack(m);
        item.addEnchantment(Enchantment.PROTECTION, 4);
        item.addEnchantment(Enchantment.UNBREAKING, 3);
        return item;
    }

    // ---------- Jalannya The Purge ----------

    boolean inPurge(Player p) {
        return purgeRunning && purgeAlive.contains(p.getUniqueId());
    }

    private List<Player> purgeReady() {
        List<Player> players = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (purgeKit.containsKey(p.getUniqueId()) && hasSession(p) && !p.isDead()) players.add(p);
        }
        return players;
    }

    private void startPurge(Player admin) {
        if (!admin(admin)) return;
        if (purgeRunning || purgeCountdown != null) {
            msg(admin, "<red>The Purge sudah berjalan.");
            return;
        }
        Location spot = getConfig().getLocation("arena-purge");
        if (spot == null || !spot.isWorldLoaded()) {
            msg(admin, "<red>Set lokasi event The Purge dulu.");
            return;
        }
        if (purgeReady().isEmpty()) {
            msg(admin, "<red>Belum ada yang gabung lewat /event.");
            return;
        }
        int[] left = {10};
        extras.intro(true, spot, purgeReady());
        purgeCountdown = getServer().getScheduler().runTaskTimer(this, () -> {
            if (left[0] == 0) {
                purgeCountdown.cancel();
                purgeCountdown = null;
                extras.endIntro(true);
                beginPurge(admin, spot);
                return;
            }
            for (Player p : spot.getWorld().getPlayers()) {
                title(p, "<red><bold>" + left[0], "<gray>The Purge segera dimulai", Sound.BLOCK_NOTE_BLOCK_PLING);
            }
            left[0]--;
        }, 0L, 20L);
    }

    private void beginPurge(Player admin, Location arena) {
        List<Player> players = purgeReady();
        if (players.isEmpty()) {
            msg(admin, "<red>Belum ada yang gabung lewat /event.");
            return;
        }
        purgeRunning = true;
        purgeKills.clear();
        purgeFinished = false;
        purgeShrinking = false;
        purgeDeathmatch = false;
        purgeElapsed = 0;
        purgeTotal = players.size();
        purgeWorld = arena.getWorld();
        WorldBorder border = purgeWorld.getWorldBorder();
        purgeOldCenter = border.getCenter();
        purgeOldSize = border.getSize();
        purgeOldWarning = border.getWarningDistance();
        purgeOldDamage = border.getDamageAmount();
        purgeOldBuffer = border.getDamageBuffer();
        border.setCenter(arena);
        border.setSize(Math.max(50, number("purge-border", 400)));
        border.setWarningDistance(5);
        border.setDamageBuffer(0);
        border.setDamageAmount(1);
        for (Player p : players) {
            purgeAlive.add(p.getUniqueId());
            String kit = purgeKitName();
            clear(p);
            p.setGameMode(GameMode.SURVIVAL);
            giveKit(p, kit);
            title(p, "<red><bold>THE PURGE!", "<gray>PvP aktif", Sound.EVENT_RAID_HORN);
        }
        extras.begin(true, players, arena);
        purgeKit.clear();
        set("open-purge", false);
    }

    private void tickPurge() {
        purgeElapsed++;
        WorldBorder border = purgeWorld.getWorldBorder();
        long shrinkAt = (long) (number("purge-shrink-minute", 10) * 60);
        long deathmatchAt = (long) (number("purge-dm-minute", 20) * 60);
        double small = Math.max(10, number("purge-dm-size", 60));
        if (!purgeShrinking && purgeElapsed >= shrinkAt && border.getSize() > small) {
            purgeShrinking = true;
            announce(purgeWorld, mm("<red>Border mulai menyusut!"));
            border.setSize(small, Math.max(1L, deathmatchAt - purgeElapsed));
        }
        if (!purgeDeathmatch && purgeElapsed >= deathmatchAt) {
            purgeDeathmatch = true;
            border.setSize(Math.min(border.getSize(), small), 5L);
            Location center = border.getCenter();
            int range = Math.max(1, (int) small / 2 - 5);
            ThreadLocalRandom r = ThreadLocalRandom.current();
            for (UUID id : purgeAlive) {
                Player p = Bukkit.getPlayer(id);
                if (p == null || p.isDead()) continue;
                int x = center.getBlockX() + r.nextInt(-range, range + 1);
                int z = center.getBlockZ() + r.nextInt(-range, range + 1);
                p.teleportAsync(new Location(purgeWorld, x + 0.5, purgeWorld.getHighestBlockYAt(x, z) + 1, z + 0.5));
            }
            for (Player p : purgeWorld.getPlayers()) {
                title(p, "<red><bold>DEATHMATCH!", "<gray>Semua ditarik ke tengah", Sound.ENTITY_ENDER_DRAGON_GROWL);
            }
        }
        long every = Math.max(60, (long) (number("airdrop-minutes", 5) * 60));
        if (on("purge-airdrop") && purgeElapsed % every == 0) autoLoot(purgeWorld);
        String name = text("purge-title");
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj = board.registerNewObjective("purge", Criteria.DUMMY, mm(name.isBlank() ? "<red><bold>THE PURGE" : name));
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        obj.numberFormat(NumberFormat.blank());
        line(obj, "a", 3, "<gray>Waktu: <white>" + time(purgeElapsed));
        line(obj, "b", 2, "<aqua>Lebar border: <white>" + Math.round(border.getSize()));
        line(obj, "c", 1, "<green>Hidup: <white>" + purgeAlive.size());
        if (on("purge-kill")) line(obj, "d", 0, "<gold>Top kill: <white>" + topKill(purgeKills));
        for (Player p : purgeWorld.getPlayers()) extras.board(true, p, board);
    }

    private void eliminatePurge(Player p) {
        if (!purgeAlive.remove(p.getUniqueId()) || !purgeRunning || purgeFinished
                || purgeTotal < 2 || !extras.lastTeam(true, purgeAlive)) return;
        purgeFinished = true;
        UUID last = purgeAlive.isEmpty() ? null : purgeAlive.iterator().next();
        getServer().getScheduler().runTaskLater(this, () -> {
            if (purgeRunning && purgeFinished) declarePurgeWinner(last);
        }, 100L);
    }

    private boolean purgeParticipant(Player p) {
        return purgeAlive.contains(p.getUniqueId()) || purgeSpectators.contains(p.getUniqueId());
    }

    private void declarePurgeWinner(UUID id) {
        purgeFinished = true;
        String winner = id == null ? "-" : Bukkit.getOfflinePlayer(id).getName();
        announce(purgeWorld, mm("<gold><bold>Pemenang The Purge: <white>" + winner));
        if (on("purge-kill")) announce(purgeWorld, mm("<gold>Top kill: <white>" + topKill(purgeKills)));
        Player champion = id == null ? null : Bukkit.getPlayer(id);
        if (!extras.win(true, purgeWorld, id) && champion != null) {
            title(champion, "<gold><bold>JUARA!", "<yellow>Kamu pemenang The Purge", Sound.UI_TOAST_CHALLENGE_COMPLETE);
            if (on("purge-animasi")) fireworks(champion, purgeWorld, () -> purgeRunning);
        }
        purgeEndTask = getServer().getScheduler().runTaskLater(this, this::stopPurge, extras.endDelay());
    }

    private void stopPurge() {
        if (purgeRunning || purgeCountdown != null) kickedPurge.clear();
        if (purgeCountdown != null) {
            purgeCountdown.cancel();
            purgeCountdown = null;
            extras.endIntro(true);
        }
        if (!purgeRunning) return;
        cancelDying(true);
        purgeRunning = false;
        if (purgeEndTask != null) purgeEndTask.cancel();
        WorldBorder border = purgeWorld.getWorldBorder();
        border.setCenter(purgeOldCenter);
        border.setSize(purgeOldSize);
        border.setWarningDistance(purgeOldWarning);
        border.setDamageAmount(purgeOldDamage);
        border.setDamageBuffer(purgeOldBuffer);
        List<UUID> players = new ArrayList<>(purgeAlive);
        players.addAll(purgeSpectators);
        purgeAlive.clear();
        purgeSpectators.clear();
        for (UUID id : players) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) restore(p);
        }
        removeSupply(purgeWorld);
        purgeWorld.getEntitiesByClass(Item.class).forEach(Item::remove);
        for (Player p : purgeWorld.getPlayers()) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        applyPurgeLobby();
        extras.end(true);
    }

    private void purgeSettings(Player p) {
        if (!admin(p)) return;
        String[][] fields = {
            {"purge-border", "Lebar border awal", "400"}, {"purge-dm-size", "Lebar border deathmatch", "60"},
            {"purge-shrink-minute", "Mulai menyusut (menit ke)", "10"}, {"purge-dm-minute", "Deathmatch (menit ke)", "20"}};
        List<DialogInput> inputs = new ArrayList<>();
        for (String[] f : fields) {
            inputs.add(DialogInput.text(f[0].replace('-', '_'), mm(f[1]))
                .initial(String.valueOf((int) number(f[0], Double.parseDouble(f[2])))).maxLength(6).build());
        }
        show(p, DialogBase.builder(mm("<red><bold>Pengaturan The Purge")).inputs(inputs).build(),
            DialogType.confirmation(
                button("<green>Simpan", (v, a) -> {
                    if (!admin(p)) return;
                    for (String[] f : fields) {
                        String value = v.getText(f[0].replace('-', '_'));
                        if (value != null && value.trim().matches("\\d+")) set(f[0], value.trim());
                    }
                    purgeMenu(p);
                }),
                button("<gray>Batal", (v, a) -> purgeMenu(p))));
    }

    // ---------- Chest info pendaftaran ----------

    private static final class Gui implements InventoryHolder {
        final String type;
        final Map<Integer, Runnable> actions = new HashMap<>();
        Inventory inventory;

        Gui(String type) { this.type = type; }

        @Override
        public Inventory getInventory() { return inventory; }
    }

    private void openList(Player p, String type, int page) {
        if (!admin(p)) return;
        boolean uhc = type.equals("uhc");
        List<Player> players = new ArrayList<>();
        for (Player t : Bukkit.getOnlinePlayers()) {
            UUID id = t.getUniqueId();
            if (uhc ? registered.contains(id) || participant(t)
                    : purgeKit.containsKey(id) || purgeAlive.contains(id) || purgeSpectators.contains(id)) players.add(t);
        }
        int current = Math.max(0, Math.min(page, (players.size() - 1) / 45));
        Gui gui = new Gui(type);
        gui.inventory = Bukkit.createInventory(gui, 54,
            mm("<dark_gray>" + (uhc ? "Speed UHC" : "The Purge") + ": " + players.size() + " pemain"));
        for (int i = current * 45, slot = 0; i < players.size() && slot < 45; i++, slot++) {
            Player t = players.get(i);
            gui.inventory.setItem(slot, info(t, type));
            gui.actions.put(slot, () -> openPlayer(p, type, t));
        }
        if (current > 0) button(gui, 45, Material.ARROW, "<yellow>Halaman sebelumnya", () -> openList(p, type, current - 1));
        button(gui, 49, Material.BARRIER, "<gray>← Kembali", () -> {
            p.closeInventory();
            if (uhc) uhcMenu(p); else purgeMenu(p);
        });
        button(gui, 50, Material.CLOCK, "<aqua>Muat ulang", () -> openList(p, type, current));
        if ((current + 1) * 45 < players.size()) button(gui, 53, Material.ARROW, "<yellow>Halaman berikutnya", () -> openList(p, type, current + 1));
        button(gui, 48, Material.IRON_BARS, "<red>Daftar kick", () -> openKicked(p, type, 0));
        p.openInventory(gui.inventory);
    }

    private void openKicked(Player p, String type, int page) {
        if (!admin(p)) return;
        Set<UUID> kicked = type.equals("uhc") ? kickedUhc : kickedPurge;
        List<UUID> ids = new ArrayList<>(kicked);
        int current = Math.max(0, Math.min(page, (ids.size() - 1) / 45));
        Gui gui = new Gui(type);
        gui.inventory = Bukkit.createInventory(gui, 54, mm("<dark_red>Di-kick: " + ids.size() + " pemain"));
        for (int i = current * 45, slot = 0; i < ids.size() && slot < 45; i++, slot++) {
            UUID id = ids.get(i);
            OfflinePlayer target = Bukkit.getOfflinePlayer(id);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            head.editMeta(SkullMeta.class, meta -> {
                meta.setOwningPlayer(target);
                meta.displayName(mm("<!italic><white>" + target.getName()));
                meta.lore(List.of(mm("<!italic>" + (target.isOnline() ? "<green>Online" : "<gray>Offline")),
                    mm("<!italic><yellow>Klik untuk unkick")));
            });
            gui.inventory.setItem(slot, head);
            gui.actions.put(slot, () -> confirmUnkick(p, type, id));
        }
        if (current > 0) button(gui, 45, Material.ARROW, "<yellow>Halaman sebelumnya", () -> openKicked(p, type, current - 1));
        button(gui, 49, Material.BARRIER, "<gray>← Kembali", () -> openList(p, type, 0));
        if ((current + 1) * 45 < ids.size()) button(gui, 53, Material.ARROW, "<yellow>Halaman berikutnya", () -> openKicked(p, type, current + 1));
        p.openInventory(gui.inventory);
    }

    private void confirmUnkick(Player p, String type, UUID id) {
        if (!admin(p)) return;
        String name = Bukkit.getOfflinePlayer(id).getName();
        Gui gui = new Gui(type);
        gui.inventory = Bukkit.createInventory(gui, 27, mm("<dark_gray>Unkick " + name + "?"));
        button(gui, 11, Material.LIME_DYE, "<green>Unkick", () -> {
            if ((type.equals("uhc") ? kickedUhc : kickedPurge).remove(id)) {
                Player target = Bukkit.getPlayer(id);
                if (target != null) tellUnkick(target, type);
                else (type.equals("uhc") ? unkickUhc : unkickPurge).add(id);
                msg(p, "<green>" + name + " di-unkick.");
            }
            openKicked(p, type, 0);
        });
        button(gui, 15, Material.BARRIER, "<gray>← Kembali", () -> openKicked(p, type, 0));
        p.openInventory(gui.inventory);
    }

    private void tellUnkick(Player target, String type) {
        boolean started = type.equals("uhc") ? running || countdown != null : purgeRunning || purgeCountdown != null;
        msg(target, started ? "<yellow>Kamu di unkick, tunggu event selanjutnya untuk gabung."
            : "<green>Kamu di unkick, masuk kembali lewat /event.");
    }

    @EventHandler
    public void onUnkickedJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (unkickUhc.remove(p.getUniqueId())) tellUnkick(p, "uhc");
        if (unkickPurge.remove(p.getUniqueId())) tellUnkick(p, "purge");
    }

    private void openPlayer(Player p, String type, Player target) {
        if (!admin(p)) return;
        Gui gui = new Gui(type);
        gui.inventory = Bukkit.createInventory(gui, 27, mm("<dark_gray>Atur " + target.getName()));
        gui.inventory.setItem(4, info(target, type));
        button(gui, 11, Material.OAK_DOOR, "<yellow>Keluarkan <gray>(boleh gabung lagi)", () -> remove(p, target, type, false));
        button(gui, 15, Material.IRON_AXE, "<red>Kick <gray>(tunggu event berikutnya)", () -> remove(p, target, type, true));
        button(gui, 22, Material.BARRIER, "<gray>← Kembali", () -> openList(p, type, 0));
        p.openInventory(gui.inventory);
    }

    private void remove(Player admin, Player target, String type, boolean kick) {
        if (!target.isOnline()) {
            msg(admin, "<red>Player sudah offline.");
        } else {
            if (kick) (type.equals("uhc") ? kickedUhc : kickedPurge).add(target.getUniqueId());
            UUID id = target.getUniqueId();
            boolean here = type.equals("uhc") ? registered.contains(id) || participant(target)
                : purgeKit.containsKey(id) || purgeAlive.contains(id) || purgeSpectators.contains(id);
            if (here) {
                leave(target);
                if (!kick) msg(target, "<yellow>Kamu dikeluarkan dari event.");
            }
            if (kick) {
                (type.equals("uhc") ? unkickUhc : unkickPurge).remove(id);
                msg(target, "<red>Kamu di kick dari event, tunggu event selanjutnya.");
            }
            msg(admin, "<green>" + target.getName() + (kick ? " di-kick." : " dikeluarkan."));
        }
        openList(admin, type, 0);
    }

    private ItemStack info(Player t, String type) {
        UUID id = t.getUniqueId();
        boolean uhc = type.equals("uhc");
        String status = (uhc ? alive : purgeAlive).contains(id) ? "<green>Bertanding"
            : (uhc ? spectators : purgeSpectators).contains(id) ? "<red>Mati (penonton)" : "<yellow>Menunggu";
        Location l = t.getLocation();
        List<String> lore = new ArrayList<>(List.of("<gray>Status: " + status,
            "<gray>Darah: <white>" + (int) Math.ceil(t.getHealth()),
            "<gray>Makanan: <white>" + t.getFoodLevel(),
            "<gray>Ping: <white>" + t.getPing() + " ms",
            "<gray>Posisi: <white>" + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ()));
        if (!uhc && purgeKit.containsKey(id)) lore.add("<gray>Kit: <white>" + purgeKit.get(id));
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        head.editMeta(SkullMeta.class, meta -> {
            meta.setOwningPlayer(t);
            meta.displayName(mm("<!italic><white>" + t.getName()));
            meta.lore(lore.stream().map(x -> mm("<!italic>" + x)).toList());
        });
        return head;
    }

    private void button(Gui gui, int slot, Material icon, String name, Runnable action) {
        ItemStack item = new ItemStack(icon);
        item.editMeta(meta -> meta.displayName(mm("<!italic>" + name)));
        gui.inventory.setItem(slot, item);
        gui.actions.put(slot, action);
    }

    @EventHandler
    public void onGuiClick(InventoryClickEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof KitEditor editor) {
            kitEditorClick(e, editor);
            return;
        }
        if (!(e.getView().getTopInventory().getHolder() instanceof Gui gui)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !admin(p)) return;
        Runnable action = gui.actions.get(e.getRawSlot());
        // Buka/tutup inventory harus di tick berikutnya
        if (action != null) getServer().getScheduler().runTask(this, action);
    }

    @EventHandler
    public void onGuiDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Gui) e.setCancelled(true);
        if (e.getView().getTopInventory().getHolder() instanceof KitEditor
                && e.getRawSlots().stream().anyMatch(slot -> slot >= 41 && slot < 54)) e.setCancelled(true);
    }

    // ---------- Animasi ----------

    private static void title(Player p, String main, String sub, Sound sound) {
        p.showTitle(Title.title(mm(main), mm(sub)));
        p.playSound(p.getLocation(), sound, 1f, 1f);
    }

    private void celebrate(Player winner) {
        if (winner == null || !on("animasi")) return;
        title(winner, "<gold><bold>JUARA!", "<yellow>Kamu pemenang Speed UHC", Sound.UI_TOAST_CHALLENGE_COMPLETE);
        fireworks(winner, world, () -> running);
    }

    private void fireworks(Player winner, World world, java.util.function.BooleanSupplier active) {
        for (long delay = 0; delay < 80; delay += 20) {
            getServer().getScheduler().runTaskLater(this, () -> {
                if (!active.getAsBoolean() || !winner.isOnline() || !winner.getWorld().equals(world)) return;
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

    // ---------- Boneka animasi tidak bisa dipukul atau diambil barangnya (termasuk creative) ----------

    private static boolean prop(org.bukkit.entity.Entity e) {
        return (e instanceof org.bukkit.entity.ArmorStand || e instanceof org.bukkit.entity.Mannequin)
            && e.getScoreboardTags().contains("zuyaevent");
    }

    @EventHandler
    public void onPropAttack(io.papermc.paper.event.player.PrePlayerAttackEntityEvent e) {
        if (prop(e.getAttacked())) e.setCancelled(true);
    }

    @EventHandler
    public void onPropDamage(EntityDamageEvent e) {
        if (prop(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onPropTake(PlayerArmorStandManipulateEvent e) {
        if (prop(e.getRightClicked())) e.setCancelled(true);
    }

    // ---------- Bantuan ----------

    private boolean admin(Player p) { return p.hasPermission("zuyaevent.admin"); }

    boolean mainWorld(World w) {
        String main = Bukkit.getWorlds().get(0).getName();
        return w.getName().equals(main) || w.getName().equals(main + "_nether") || w.getName().equals(main + "_the_end");
    }

    private boolean on(String key) { return getConfig().getBoolean(key, key.startsWith("staff-") || key.equals("veinmine") || key.equals("animasi")
        || key.equals("timber") || key.equals("masak") || key.equals("kill")
        || key.equals("purge-veinmine") || key.equals("purge-timber") || key.equals("purge-head")
        || key.equals("purge-kill") || key.equals("purge-animasi") || key.equals("purge-airdrop")
        || key.equals("kill-animasi") || key.equals("purge-kill-animasi")
        || key.equals("kit") || key.equals("head") || key.equals("airdrop") || key.equals("deathmatch") || key.startsWith("lobby-")); }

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

    static ActionButton button(String label, DialogActionCallback cb) {
        ClickCallback.Options opts = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(5)).build();
        return ActionButton.builder(mm(label)).width(180).action(DialogAction.customClick(cb, opts)).build();
    }

    static void menu(Player p, String title, List<ActionButton> buttons, int columns) {
        show(p, DialogBase.builder(mm(title)).build(),
            DialogType.multiAction(buttons).columns(columns)
                .exitAction(ActionButton.builder(mm("Tutup")).build()).build());
    }

    private static void show(Player p, DialogBase base, DialogType type) {
        p.showDialog(Dialog.create(f -> f.empty().base(base).type(type)));
    }
}
