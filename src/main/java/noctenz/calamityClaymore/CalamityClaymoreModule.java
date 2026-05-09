package noctenz.calamityClaymore;

import noctenz.aetherCore.AetherCore;
import noctenz.aetherCore.Module;
import noctenz.aetherCore.utils.ActionBar;

import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;

public class CalamityClaymoreModule implements Module {

    private CalamityClaymore calamityClaymore;
    private EtherealPendulum etherealPendulum;

    @Override
    public void onEnable(AetherCore core) {
        AetherCore hudPlugin =
                (AetherCore) Bukkit.getPluginManager().getPlugin("AetherCore");
        if (hudPlugin == null) {
            core.getLogger().severe("SeleneHUD not found!");
            return;
        }

        ActionBar actionBar = hudPlugin.getActionBar();

        calamityClaymore = new CalamityClaymore(core, actionBar);
        core.registerListener(calamityClaymore);

        etherealPendulum = new EtherealPendulum(core);
        core.registerListener(etherealPendulum);

        core.getLogger().info("CalamityClaymore module enabled.");
    }

    @Override
    public void onDisable() {
        if (calamityClaymore != null) {
            HandlerList.unregisterAll(calamityClaymore);
        }
        if (etherealPendulum != null) {
            HandlerList.unregisterAll(etherealPendulum);
        }
        System.out.println("CalamityClaymore module disabled.");
    }

    @Override
    public String getName() {
        return "CalamityClaymore";
    }
}