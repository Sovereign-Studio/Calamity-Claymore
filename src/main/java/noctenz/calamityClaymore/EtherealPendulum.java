package noctenz.calamityClaymore;

import org.bukkit.*;
import org.bukkit.boss.*;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;

public class EtherealPendulum implements Listener {

    private final JavaPlugin plugin;

    private final Map<UUID, Long> hoverCooldown = new HashMap<>();
    private final Map<UUID, Long> slamCooldown  = new HashMap<>();
    private final Map<UUID, Long> quakeCooldown = new HashMap<>();

    private final Set<UUID> hovering    = new HashSet<>();
    private final Set<UUID> canSlam     = new HashSet<>();
    private final Set<UUID> inQuakeJump = new HashSet<>();
    private final Set<UUID> ignoreFall  = new HashSet<>();

    static String NAME;
    private int MODEL_DATA;
    private long HOVER_CD;
    private long SLAM_CD;
    private long QUAKE_CD;

    public EtherealPendulum(JavaPlugin plugin, FileConfiguration config) {
        this.plugin = plugin;

        NAME      = config != null ? config.getString("ethereal-pendulum.name", "Ethereal Pendulum")    : "Ethereal Pendulum";
        MODEL_DATA = config != null ? config.getInt("ethereal-pendulum.model-data", 29001)              : 29001;
        HOVER_CD  = config != null ? config.getLong("ethereal-pendulum.hover-cooldown", 8000)           : 8000;
        SLAM_CD   = config != null ? config.getLong("ethereal-pendulum.slam-cooldown", 12000)           : 12000;
        QUAKE_CD  = config != null ? config.getLong("ethereal-pendulum.quake-cooldown", 15000)          : 15000;
    }

    private boolean isPendulum(ItemStack item) {
        if (item == null || item.getType() != Material.MACE) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasDisplayName()) return false;
        return ChatColor.stripColor(meta.getDisplayName()).equals(NAME);
    }

    private boolean isHolding(Player p) {
        return isPendulum(p.getInventory().getItemInMainHand());
    }

    private long cdLeft(Map<UUID, Long> map, UUID id, long cd) {
        long elapsed = System.currentTimeMillis() - map.getOrDefault(id, 0L);
        return Math.max(0, cd - elapsed);
    }

    private LivingEntity getNearestLookingTarget(Player p, double maxDist) {
        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;

        Vector dir = p.getLocation().getDirection().normalize();
        Vector eye = p.getEyeLocation().toVector();

        for (Entity ent : p.getNearbyEntities(maxDist, maxDist, maxDist)) {
            if (!(ent instanceof LivingEntity le)) continue;
            if (ent == p) continue;

            Vector toEnt = ent.getLocation().add(0, 1, 0).toVector().subtract(eye);
            double dist = toEnt.length();
            if (dist > maxDist) continue;

            double dot = toEnt.normalize().dot(dir);
            if (dot < 0.7) continue; // ~45 derajat cone

            double score = (1 - dot) * 10 + dist * 0.3;
            if (score < bestScore) {
                bestScore = score;
                best = le;
            }
        }

        return best;
    }

    // ─────────────────────────────────────────────
    //  SKILL 1 — RIGHT CLICK: Wind Ascend + Hover
    // ─────────────────────────────────────────────

    @EventHandler
    public void onRightClick(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR &&
                e.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        Player p = e.getPlayer();
        if (!isHolding(p)) return;
        if (hovering.contains(p.getUniqueId())) return;

        UUID id = p.getUniqueId();
        long cd = cdLeft(hoverCooldown, id, HOVER_CD);
        if (cd > 0) {
            p.sendMessage(ChatColor.RED + "Wind Ascend cooldown: " + (cd / 1000.0) + "s");
            return;
        }

        e.setCancelled(true);
        hoverCooldown.put(id, System.currentTimeMillis());

        p.setVelocity(new Vector(0, 1.8, 0));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 1.2f);
        p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation().add(0, 1, 0), 20, 0.3, 0.3, 0.3, 0.05);

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;

            hovering.add(id);
            canSlam.add(id);
            ignoreFall.add(id);

            new BukkitRunnable() {
                int ticks = 0;
                final int HOVER_TICKS = 30;

                @Override
                public void run() {
                    if (!p.isOnline() || ticks >= HOVER_TICKS) {
                        endHover(p);
                        cancel();
                        return;
                    }

                    Vector vel = p.getVelocity();
                    p.setVelocity(new Vector(vel.getX() * 0.1, 0, vel.getZ() * 0.1));

                    p.getWorld().spawnParticle(
                            Particle.SNOWFLAKE,
                            p.getLocation().add(0, 0.1, 0),
                            5, 0.4, 0.1, 0.4, 0.01
                    );

                    double remaining = (HOVER_TICKS - ticks) / 20.0;
                    p.sendActionBar(ChatColor.AQUA + "⏱ Hover: " +
                            String.format("%.1f", remaining) + "s  " +
                            ChatColor.YELLOW + "[Left Click = Dive]");

                    ticks++;
                }
            }.runTaskTimer(plugin, 0, 1);

        }, 10L);
    }

    private void endHover(Player p) {
        UUID id = p.getUniqueId();
        hovering.remove(id);
        canSlam.remove(id);
        p.sendActionBar(ChatColor.GRAY + "Hover ended.");
    }

    // ─────────────────────────────────────────────
    //  SKILL 2 — LEFT CLICK saat hover: Dive Slam
    // ─────────────────────────────────────────────

    @EventHandler
    public void onSwingArm(PlayerAnimationEvent e) {
        if (e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;

        Player p = e.getPlayer();
        if (!isHolding(p)) return;

        UUID id = p.getUniqueId();
        if (!hovering.contains(id) || !canSlam.contains(id)) return;

        long cd = cdLeft(slamCooldown, id, SLAM_CD);
        if (cd > 0) {
            p.sendMessage(ChatColor.RED + "Dive Slam cooldown: " + (cd / 1000.0) + "s");
            return;
        }

        LivingEntity target = getNearestLookingTarget(p, 20);
        if (target == null) {
            p.sendActionBar(ChatColor.RED + "No target in sight!");
            return;
        }

        hovering.remove(id);
        canSlam.remove(id);
        slamCooldown.put(id, System.currentTimeMillis());

        diveToTarget(p, target);
    }

    private void diveToTarget(Player p, LivingEntity target) {
        UUID id = p.getUniqueId();

        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 0.6f);
        p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, p.getLocation(), 10, 0.5, 0.5, 0.5);

        ignoreFall.add(id);

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                if (!p.isOnline() || ticks++ > 60) {
                    cancel();
                    return;
                }

                // Hitung ulang arah ke target setiap tick agar akurat
                Vector dir = target.getLocation().add(0, 1, 0)
                        .toVector()
                        .subtract(p.getLocation().toVector())
                        .normalize()
                        .multiply(1.8); // paksa terus meluncur ke target

                p.setVelocity(dir); // override velocity tiap tick, lawan gravity

                // Partikel trail
                p.getWorld().spawnParticle(
                        Particle.CRIT,
                        p.getLocation().add(0, 1, 0),
                        5, 0.2, 0.2, 0.2, 0.05
                );

                double dist = p.getLocation().distance(target.getLocation());
                if (dist <= 1.8) {
                    impactSlam(p, target.getLocation(), 3.5, 30);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 1L); // mulai langsung, bukan delay 2L
    }

    // ─────────────────────────────────────────────
    //  SKILL 3 — SNEAK: Quake Jump
    // ─────────────────────────────────────────────

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking()) return;

        Player p = e.getPlayer();
        if (!isHolding(p)) return;
        if (!p.isOnGround()) return;

        UUID id = p.getUniqueId();
        long cd = cdLeft(quakeCooldown, id, QUAKE_CD);
        if (cd > 0) {
            p.sendMessage(ChatColor.RED + "Quake Jump cooldown: " + (cd / 1000.0) + "s");
            return;
        }

        quakeCooldown.put(id, System.currentTimeMillis());
        inQuakeJump.add(id);
        ignoreFall.add(id);

        p.setVelocity(new Vector(0, 0.95, 0));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.7f);
        p.getWorld().spawnParticle(Particle.EXPLOSION, p.getLocation(), 3, 0.3, 0.1, 0.3);

        new BukkitRunnable() {
            int t = 0;
            @Override
            public void run() {
                if (!p.isOnline() || t++ > 25) { cancel(); return; }
                p.getWorld().spawnParticle(
                        Particle.CLOUD,
                        p.getLocation().add(0, 0.5, 0),
                        8, 0.3, 0.2, 0.3, 0.02
                );
            }
        }.runTaskTimer(plugin, 0L, 1L);

        new BukkitRunnable() {
            int wait = 0;
            boolean peaked = false;

            @Override
            public void run() {
                if (!p.isOnline()) { cancel(); return; }
                if (wait++ < 5) return;

                if (p.getVelocity().getY() < 0) peaked = true;

                if (peaked && p.isOnGround()) {
                    inQuakeJump.remove(id);
                    quakeLand(p);
                    cancel();
                }

                if (wait > 80) { inQuakeJump.remove(id); cancel(); }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void quakeLand(Player p) {
        Location ground = p.getLocation();
        World world = ground.getWorld();

        world.playSound(ground, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.5f);
        world.playSound(ground, Sound.BLOCK_STONE_BREAK, 1f, 0.4f);
        world.spawnParticle(Particle.EXPLOSION, ground, 6, 1.0, 0.1, 1.0);
        world.spawnParticle(Particle.BLOCK_CRUMBLE, ground, 80, 2.0, 0.3, 2.0,
                Material.STONE.createBlockData());
        world.spawnParticle(Particle.CLOUD, ground.clone().add(0, 0.5, 0),
                40, 2.5, 0.2, 2.5, 0.04);

        for (double angle = 0; angle < Math.PI * 2; angle += Math.PI / 16) {
            for (double r = 1; r <= 7; r += 1.5) {
                Location ring = ground.clone().add(
                        Math.cos(angle) * r, 0.1, Math.sin(angle) * r
                );
                world.spawnParticle(Particle.CRIT, ring, 2, 0.1, 0.05, 0.1, 0.01);
            }
        }

        for (Entity ent : world.getNearbyEntities(ground, 7, 4, 7)) {
            if (!(ent instanceof LivingEntity le) || ent == p) continue;

            Vector kb = ent.getLocation().toVector()
                    .subtract(ground.toVector())
                    .normalize()
                    .multiply(1.8)
                    .setY(0.7);

            le.damage(10, p);

            Bukkit.getScheduler().runTask(plugin, () -> {
                le.setNoDamageTicks(0);
                le.setVelocity(kb);
            });
        }

        p.sendTitle("", ChatColor.GRAY + "✦ Quake!", 0, 8, 4);
    }

    // ─────────────────────────────────────────────
    //  IMPACT SLAM
    // ─────────────────────────────────────────────

    private void impactSlam(Player p, Location center, double radius, int damage) {
        World world = center.getWorld();

        world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.8f);
        world.spawnParticle(Particle.EXPLOSION, center, 4, 0.5, 0.2, 0.5);
        world.spawnParticle(Particle.SWEEP_ATTACK, center.clone().add(0, 1, 0),
                15, 0.6, 0.4, 0.6);
        world.spawnParticle(Particle.CRIT, center.clone().add(0, 1, 0),
                20, 0.5, 0.5, 0.5, 0.1);

        for (Entity ent : world.getNearbyEntities(center, radius, radius, radius)) {
            if (!(ent instanceof LivingEntity le) || ent == p) continue;

            le.damage(damage, p);

            Vector kb = ent.getLocation().toVector()
                    .subtract(center.toVector())
                    .normalize()
                    .multiply(1.2)
                    .setY(0.5);

            Bukkit.getScheduler().runTask(plugin, () -> {
                le.setNoDamageTicks(0);
                le.setVelocity(kb);
            });
        }
    }

    // ─────────────────────────────────────────────
    //  SKIP FALL DAMAGE
    // ─────────────────────────────────────────────

    @EventHandler
    public void onFallDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!ignoreFall.contains(p.getUniqueId())) return;

        e.setCancelled(true);
        ignoreFall.remove(p.getUniqueId());
    }
}