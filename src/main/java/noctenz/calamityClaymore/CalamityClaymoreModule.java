package noctenz.calamityClaymore;

import noctenz.aetherCore.AetherCore;
import noctenz.aetherCore.Module;
import noctenz.aetherCore.utils.ActionBar;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.HandlerList;

import java.io.File;
import java.util.List;

public class CalamityClaymoreModule implements Module {

    private CalamityClaymore calamityClaymore;
    private EtherealPendulum etherealPendulum;
    private FileConfiguration config;

    @Override
    public void initConfig(File configFolder) {
        File file = new File(configFolder, "config.yml");

        if (!file.exists()) {
            try {
                file.createNewFile();
                FileConfiguration def = YamlConfiguration.loadConfiguration(file);

                def.set("calamity-claymore.name", "Calamity Claymore");
                def.set("calamity-claymore.model-ignis", 28061);
                def.set("calamity-claymore.model-glacier", 28062);
                def.set("calamity-claymore.switch-cooldown", 5000);
                def.set("calamity-claymore.stack-reset-time", 4000);

                def.set("ethereal-pendulum.name", "Ethereal Pendulum");
                def.set("ethereal-pendulum.model-data", 29001);
                def.set("ethereal-pendulum.hover-cooldown", 8000);
                def.set("ethereal-pendulum.slam-cooldown", 12000);
                def.set("ethereal-pendulum.quake-cooldown", 15000);

                def.save(file);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        config = YamlConfiguration.loadConfiguration(file);
    }

    @Override
    public void onEnable(AetherCore core) {
        AetherCore hudPlugin =
                (AetherCore) Bukkit.getPluginManager().getPlugin("AetherCore");
        if (hudPlugin == null) {
            core.getLogger().severe("AetherCore not found!");
            return;
        }

        ActionBar actionBar = hudPlugin.getActionBar();

        calamityClaymore = new CalamityClaymore(core, actionBar, config);
        core.registerListener(calamityClaymore);

        etherealPendulum = new EtherealPendulum(core, config);
        core.registerListener(etherealPendulum);

        core.getLogger().info("CalamityClaymore module enabled.");
    }

    @Override
    public void onDisable() {
        if (calamityClaymore != null) HandlerList.unregisterAll(calamityClaymore);
        if (etherealPendulum != null) HandlerList.unregisterAll(etherealPendulum);
        System.out.println("CalamityClaymore module disabled.");
    }

    @Override
    public List<String> getNames() {
        if (config != null) {
            return List.of(
                    config.getString("calamity-claymore.name", CalamityClaymore.NAME),
                    config.getString("ethereal-pendulum.name", EtherealPendulum.NAME)
            );
        }
        return List.of(CalamityClaymore.NAME, EtherealPendulum.NAME);
    }
}