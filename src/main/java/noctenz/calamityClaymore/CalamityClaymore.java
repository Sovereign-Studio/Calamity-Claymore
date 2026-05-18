package noctenz.calamityClaymore;

import noctenz.aetherCore.utils.ActionBar;
import org.bukkit.*;
import org.bukkit.boss.*;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;

public class CalamityClaymore implements Listener {

    static String NAME;

    private int MODEL_IGNIS;
    private int MODEL_GLACIER;
    private long SWITCH_CD;
    private long STACK_RESET_TIME;

    private final JavaPlugin plugin;
    private final ActionBar hud;

    private final Map<UUID, Long> switchCooldown = new HashMap<>();
    private final Map<String, Long> hitCooldown = new HashMap<>();
    private final Map<UUID, Long> eruptionCooldown = new HashMap<>();
    private final Map<UUID, Long> glacierSkillCooldown = new HashMap<>();

    private final Map<UUID, Integer> playerStacks = new HashMap<>();
    private final Map<UUID, Mode> stackMode = new HashMap<>();
    private final Map<UUID, Long> stackGainCooldown = new HashMap<>();
    private final Map<UUID, Long> lastHitTime = new HashMap<>();
    private final Map<UUID, BossBar> stackBars = new HashMap<>();

    public enum Mode {
        IGNIS, GLACIER
    }

    public CalamityClaymore(JavaPlugin plugin, ActionBar hud, FileConfiguration config) {
        this.plugin = plugin;
        this.hud = hud;

        NAME             = config != null ? config.getString("calamity-claymore.name", "Calamity Claymore") : "Calamity Claymore";
        MODEL_IGNIS      = config != null ? config.getInt("calamity-claymore.model-ignis", 28061)           : 28061;
        MODEL_GLACIER    = config != null ? config.getInt("calamity-claymore.model-glacier", 28062)         : 28062;
        SWITCH_CD        = config != null ? config.getLong("calamity-claymore.switch-cooldown", 5000)       : 5000;
        STACK_RESET_TIME = config != null ? config.getLong("calamity-claymore.stack-reset-time", 4000)      : 4000;

        startBossbarTask();
    }

    private void startBossbarTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long now = System.currentTimeMillis();

            for (UUID id : new HashSet<>(playerStacks.keySet())) {
                Player p = Bukkit.getPlayer(id);
                if (p == null) continue;

                long last = lastHitTime.getOrDefault(id, now);

                if (now - last >= STACK_RESET_TIME) {
                    playerStacks.remove(id);
                    stackMode.remove(id);

                    BossBar bar = stackBars.remove(id);
                    if (bar != null) bar.removeAll();
                    continue;
                }

                updateBossBar(p);
            }
        }, 0, 2);
    }

    private boolean isClaymore(ItemStack item) {
        if (item == null || item.getType() != Material.NETHERITE_SWORD) return false;

        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasDisplayName()) return false;

        return ChatColor.stripColor(meta.getDisplayName()).equals(NAME);
    }

    private Mode getModeFromItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return Mode.GLACIER;

        ItemMeta meta = item.getItemMeta();
        if (!meta.hasLore()) return Mode.GLACIER;

        for (String line : meta.getLore()) {
            String s = ChatColor.stripColor(line);

            if (s.equalsIgnoreCase("Claymore Form: Ignis")) return Mode.IGNIS;
            if (s.equalsIgnoreCase("Claymore Form: Glacier")) return Mode.GLACIER;
        }
        return Mode.GLACIER;
    }

    private void updateBossBar(Player player) {
        UUID id = player.getUniqueId();

        int stack = playerStacks.getOrDefault(id, 0);
        long lastHit = lastHitTime.getOrDefault(id, System.currentTimeMillis());

        Mode mode = stackMode.getOrDefault(id, Mode.GLACIER);
        BossBar bar = stackBars.get(id);

        String title = (mode == Mode.IGNIS)
                ? "§x§f§e§4§8§0§7🔥 Pyro Stacks: §f" + stack
                : "§x§8§8§b§e§d§a❄ Cryo Stacks: §f" + stack;

        BarColor color = (mode == Mode.IGNIS) ? BarColor.RED : BarColor.BLUE;

        if (bar == null) {
            bar = Bukkit.createBossBar(title, color, BarStyle.SEGMENTED_6);
            bar.addPlayer(player);
            stackBars.put(id, bar);
        }

        double progress = 1 - ((System.currentTimeMillis() - lastHit) / (double) STACK_RESET_TIME);
        bar.setProgress(Math.max(0, progress));
        bar.setTitle(title);
    }

    @EventHandler
    public void onGlacierRightClick(PlayerInteractEvent e){
        if(e.getAction()!=Action.RIGHT_CLICK_AIR&&e.getAction()!=Action.RIGHT_CLICK_BLOCK)return;

        Player player=e.getPlayer();
        ItemStack item=player.getInventory().getItemInMainHand();

        if(!isClaymore(item))return;
        if(getModeFromItem(item)!=Mode.GLACIER)return;

        double cost=75;

        if(hud.getMana(player)<cost){
            player.sendMessage(ChatColor.RED+"Not enough mana!");
            return;
        }

        UUID id=player.getUniqueId();
        long now=System.currentTimeMillis();

        if(glacierSkillCooldown.containsKey(id)&&now-glacierSkillCooldown.get(id)<4000){
            player.sendMessage(ChatColor.RED+"Skill cooldown!");
            return;
        }

        hud.useMana(player,cost);
        glacierSkillCooldown.put(id,now);

        Location start=player.getLocation().add(0,0.1,0);

        Vector dir=player.getLocation().getDirection();
        dir.setY(0).normalize();

        player.getWorld().playSound(player.getLocation(),Sound.BLOCK_GLASS_BREAK,1f,1.2f);

        for(int i=1;i<=3;i++){
            int step=i;

            Bukkit.getScheduler().runTaskLater(plugin,()->{
                Location loc=start.clone().add(dir.clone().multiply(step*2));
                spawnGlacierSword(player,loc,dir);
            },i*5L);
        }
    }

    private void spawnGlacierSword(Player player,Location loc,Vector dir){
        World world=loc.getWorld();

        Location spawnLoc=loc.clone().add(0,2.5,0);

        ArmorStand stand=world.spawn(spawnLoc,ArmorStand.class,as->{
            as.setInvisible(true);
            as.setMarker(true);
            as.setGravity(true);
            as.setInvulnerable(true);
            as.setSilent(true);
        });

        ItemStack sword=new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta=sword.getItemMeta();
        meta.setCustomModelData(28062);
        sword.setItemMeta(meta);

        stand.getEquipment().setHelmet(sword);

        world.playSound(spawnLoc,Sound.ENTITY_ENDER_DRAGON_FLAP,0.6f,1.4f);

        new BukkitRunnable(){
            double yOffset=2.5;

            @Override
            public void run(){
                yOffset-=0.35;

                if(yOffset<=0){
                    stand.teleport(loc);

                    world.spawnParticle(Particle.BLOCK_CRUMBLE,loc,25,0.3,0.3,0.3,Material.PACKED_ICE.createBlockData());
                    world.spawnParticle(Particle.SNOWFLAKE,loc.clone().add(0,0.5,0),20,0.3,0.4,0.3);
                    world.playSound(loc,Sound.BLOCK_GLASS_BREAK,1f,1f);

                    for(Entity ent:world.getNearbyEntities(loc,2.2,2.2,2.2)){
                        if(!(ent instanceof LivingEntity le)||ent==player)continue;

                        le.damage(20,player);
                    }

                    Bukkit.getScheduler().runTaskLater(plugin,stand::remove,10L);
                    cancel();
                    return;
                }

                stand.teleport(loc.clone().add(0,yOffset,0));
            }
        }.runTaskTimer(plugin,0,1);
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking()) return;

        Player p = e.getPlayer();
        if (!isClaymore(p.getInventory().getItemInMainHand())) return;

        switchMode(p);
    }

    private void switchMode(Player p) {
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();

        if (switchCooldown.containsKey(id) && now - switchCooldown.get(id) < SWITCH_CD) {
            p.sendMessage("§cSkill cooldown!");
            return;
        }

        ItemStack item = p.getInventory().getItemInMainHand();
        Mode current = getModeFromItem(item);
        Mode next = (current == Mode.IGNIS) ? Mode.GLACIER : Mode.IGNIS;

        double cost = hud.getMaxStamina(p) * 0.17;
        if (hud.getStamina(p) < cost) {
            p.sendMessage("§cNot enough stamina!");
            return;
        }

        hud.useStamina(p, cost);
        switchCooldown.put(id, now);

        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;

        meta.setCustomModelData(next == Mode.IGNIS ? MODEL_IGNIS : MODEL_GLACIER);

        List<String> lore = meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        boolean found = false;

        for (int i = 0; i < lore.size(); i++) {
            String s = ChatColor.stripColor(lore.get(i));
            if (!s.startsWith("Claymore Form:")) continue;

            lore.set(i, ChatColor.GRAY + "Claymore Form: " + ChatColor.WHITE + (next == Mode.IGNIS ? "Ignis" : "Glacier"));
            found = true;
            break;
        }

        if (!found) {
            lore.add(ChatColor.GRAY + "Claymore Form: " + ChatColor.WHITE + (next == Mode.IGNIS ? "Ignis" : "Glacier"));
        }

        meta.setLore(lore);
        item.setItemMeta(meta);

        p.sendMessage(ChatColor.GRAY + "Claymore Form: " + ChatColor.WHITE + (next == Mode.IGNIS ? "Ignis" : "Glacier"));
    }

    @EventHandler
    public void onHit(EntityDamageByEntityEvent e) {
        if (e.isCancelled()) return;
        if (!(e.getDamager() instanceof Player player)) return;
        if (!(e.getEntity() instanceof LivingEntity target)) return;

        ItemStack item = player.getInventory().getItemInMainHand();
        if (!isClaymore(item)) return;

        long now = System.currentTimeMillis();
        String key = player.getUniqueId() + ":" + target.getUniqueId();

        if (hitCooldown.containsKey(key) && now - hitCooldown.get(key) < 200) return;
        hitCooldown.put(key, now);

        UUID id = player.getUniqueId();
        Mode mode = getModeFromItem(item);

        long lastGain = stackGainCooldown.getOrDefault(id, 0L);

        // gain stack hanya 1x walau multi target
        if (now - lastGain >= 300) {
            stackGainCooldown.put(id, now);

            Mode prev = stackMode.get(id);
            if (prev != null && prev != mode) playerStacks.put(id, 0);

            stackMode.put(id, mode);

            int stack = playerStacks.getOrDefault(id, 0) + 1;
            playerStacks.put(id, stack);
            lastHitTime.put(id, now);

            updateBossBar(player);

            if (mode == Mode.IGNIS) {
                handleIgnis(player, target, stack);
                return;
            }

            handleGlacier(player, target, stack);
            return;
        }

        int stack = playerStacks.getOrDefault(id, 0);

        if (mode == Mode.IGNIS) {
            handleIgnis(player, target, stack);
            return;
        }

        handleGlacier(player, target, stack);
    }

    private void handleGlacier(Player player, LivingEntity target, int stack) {
        int amp = Math.min(stack - 1, 4);

        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, amp));

        target.getWorld().spawnParticle(
                Particle.SNOWFLAKE,
                target.getLocation().add(0, 1, 0),
                10,
                0.3, 0.3, 0.3
        );

        if (stack < 5) return;

        UUID id = player.getUniqueId();

        playerStacks.put(id, 0);
        stackMode.remove(id);

        BossBar bar = stackBars.remove(id);
        if (bar != null) bar.removeAll();

        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 10));

        target.getWorld().spawnParticle(
                Particle.BLOCK_CRUMBLE,
                target.getLocation(),
                40,
                0.5, 0.5, 0.5,
                Material.ICE.createBlockData()
        );

        target.getWorld().playSound(target.getLocation(), Sound.BLOCK_GLASS_BREAK, 1f, 0.8f);
    }

    private void handleIgnis(Player player, LivingEntity target, int stack) {
        target.setFireTicks(60);
        if (stack < 3) return;

        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();

        if (eruptionCooldown.containsKey(id) && now - eruptionCooldown.get(id) < 500) return;
        eruptionCooldown.put(id, now);

        playerStacks.put(id, 0);

        BossBar bar = stackBars.remove(id);
        if (bar != null) bar.removeAll();

        Location center = target.getLocation();

        player.getWorld().spawnParticle(Particle.EXPLOSION, center, 5);
        player.getWorld().playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.9f);

        spawnLavaExplosion(center);

        for (Entity e : player.getNearbyEntities(3, 3, 3)) {
            if (!(e instanceof LivingEntity le) || e == player) continue;

            le.damage(4, player);

            Vector v = le.getLocation().toVector()
                    .subtract(player.getLocation().toVector())
                    .normalize()
                    .multiply(0.5)
                    .setY(0.9);

            Bukkit.getScheduler().runTask(plugin, () -> {
                le.setNoDamageTicks(0);
                le.setVelocity(v);
            });
        }
    }

    private void spawnLavaExplosion(Location center) {
        World world = center.getWorld();
        Random r = new Random();

        for (int i = 0; i < 6; i++) {
            double angle = r.nextDouble() * Math.PI * 2;
            double radius = r.nextDouble() * 3;

            Location base = center.clone().add(
                    Math.cos(angle) * radius,
                    -1,
                    Math.sin(angle) * radius
            );

            if (!base.getBlock().getType().isSolid()) continue;

            world.spawnParticle(Particle.LAVA, base.clone().add(0.5, 1, 0.5), 15);

            FallingBlock fb = world.spawnFallingBlock(
                    base.clone().add(0.5, 1, 0.5),
                    Material.MAGMA_BLOCK.createBlockData()
            );

            fb.setDropItem(false);
            fb.setHurtEntities(false);

            fb.setVelocity(new Vector(
                    (r.nextDouble() - 0.5) * 0.7,
                    0.8 + r.nextDouble() * 0.4,
                    (r.nextDouble() - 0.5) * 0.7
            ));

            Bukkit.getScheduler().runTaskLater(plugin, fb::remove, 20);
        }
    }
}