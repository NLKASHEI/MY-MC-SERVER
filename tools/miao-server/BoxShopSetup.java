package cn.nankexi;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import org.bukkit.configuration.file.YamlConfiguration;

final class BoxShopSetup {
    static void apply(MiaoServer plugin) {
        File marker = new File(plugin.getDataFolder(), "box-shop-v0928.done");
        if (marker.exists()) return;
        File plugins = plugin.getDataFolder().getParentFile();
        try {
            File drops = new File(plugins, "EconomyShopGUI/shops/nlk_drops.yml");
            var catalog = new YamlConfiguration();
            catalog.load(drops);
            boolean changed = false;
            var pages = Objects.requireNonNull(catalog.getConfigurationSection("pages"));
            for (String key : pages.getKeys(true)) {
                if (!key.endsWith(".material") || !"GLOW_INK_SAC".equals(pages.getString(key))) continue;
                String buy = key.substring(0, key.length() - ".material".length()) + ".buy";
                if (pages.getDouble(buy, -1) == -1) {
                    pages.set(buy, 6);
                    changed = true;
                }
            }
            if (changed) save(drops, catalog);

            File menu = new File(plugins, "DeluxeMenus/gui_menus/systemshop.yml");
            var layout = new YamlConfiguration();
            layout.load(menu);
            if (!layout.contains("items.sellbox")) {
                var source = new YamlConfiguration();
                try (var input = plugin.getResource("systemshop-menu.yml")) {
                    source.load(new InputStreamReader(Objects.requireNonNull(input), StandardCharsets.UTF_8));
                }
                var button = Objects.requireNonNull(source.getConfigurationSection("items.sellbox"));
                var items = Objects.requireNonNull(layout.getConfigurationSection("items"));
                int slot = button.getInt("slot");
                var occupying = items.getKeys(false).stream().filter(key -> {
                    var entry = items.getConfigurationSection(key);
                    return entry != null && (entry.getInt("slot", -1) == slot || entry.getIntegerList("slots").contains(slot));
                }).toList();
                boolean defaultFrame = occupying.size() == 1 && occupying.getFirst().equals("frame_20")
                        && " ".equals(items.getString("frame_20.display_name"))
                        && items.getStringList("frame_20.left_click_commands").isEmpty()
                        && items.getStringList("frame_20.right_click_commands").isEmpty();
                if (occupying.isEmpty() || defaultFrame) {
                    if (defaultFrame) items.set("frame_20", null);
                    items.createSection("sellbox", button.getValues(false));
                    save(menu, layout);
                } else {
                    plugin.getLogger().warning("系统商店第 20 格已有自定义按钮。潜影盒回收可用 /miao sellbox。");
                }
            }
            Files.writeString(marker.toPath(), "Glow ink and shulker-box sales configured\n");
        } catch (Exception error) {
            throw new IllegalStateException("Cannot configure shulker-box sales", error);
        }
    }

    private static void save(File file, YamlConfiguration config) throws java.io.IOException {
        var temporary = file.toPath().resolveSibling(file.getName() + ".box-sales-tmp");
        config.save(temporary.toFile());
        Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
