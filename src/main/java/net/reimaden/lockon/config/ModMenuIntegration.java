package net.reimaden.lockon.config;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import me.shedaniel.autoconfig.AutoConfigClient;

public class ModMenuIntegration implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        // 26.3 的 Cloth Config 把界面构建工厂移到了 AutoConfigClient
        return parent -> AutoConfigClient.getConfigScreen(LockOnConfig.class, parent).get();
    }
}
