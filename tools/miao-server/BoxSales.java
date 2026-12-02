package cn.nankexi;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.ShulkerBox;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import me.gypopo.economyshopgui.api.EconomyShopGUIHook;
import me.gypopo.economyshopgui.util.EconomyType;
import net.milkbowl.vault.economy.Economy;

final class BoxSales implements Listener {
    private final MiaoServer plugin;
    private final MiaoInterface ui;
    record Quote(ItemStack box, int count, double total) {}

    private static final class Confirmation implements InventoryHolder {
        Inventory inventory;
        final Sale sale;
        boolean used;
        Confirmation(Sale sale) { this.sale = sale; }
        public Inventory getInventory() { return inventory; }
    }

    BoxSales(MiaoServer plugin, MiaoInterface ui) {
        this.plugin = plugin;
        this.ui = ui;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    void open(Player player) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> preview(player), 2);
    }

    private boolean allowed(Player player) {
        return player.isOnline() && ui.community.trading(player)
                && player.hasPermission("economyshopgui.sellgui")
                && player.hasPermission("economyshopgui.sellgui.nlk_resources")
                && Bukkit.getPluginManager().isPluginEnabled("EconomyShopGUI");
    }

    private void preview(Player player) {
        if (!allowed(player)) {
            ui.community.say(player, "当前无法使用矿产回收。");
            return;
        }
        ItemStack original = player.getInventory().getItemInMainHand().clone();
        Quote quote = quote(player, original);
        if (quote == null) {
            ui.community.say(player, "请主手拿着装有可回收矿物的单个潜影盒。");
            return;
        }
        Confirmation holder = new Confirmation(new Sale(player.getUniqueId(), player.getInventory().getHeldItemSlot(), original, quote));
        holder.inventory = Bukkit.createInventory(holder, 27, "潜影盒矿产回收");
        holder.inventory.setItem(13, button(Material.SHULKER_BOX, "§e回收预览",
                "§7矿物数量 §f" + quote.count(), "§7预计到账 §6" + money(quote.total()) + " 金币"));
        holder.inventory.setItem(11, button(Material.LIME_CONCRETE, "§a确认出售", "§7潜影盒及其余物品留在手中"));
        holder.inventory.setItem(15, button(Material.RED_CONCRETE, "§c取消", "§7返回系统商店"));
        holder.inventory.setItem(4, button(Material.PAPER, "§f只回收矿产交易分类中的普通物品"));
        player.openInventory(holder.inventory);
    }

    private record Sale(java.util.UUID owner, int slot, ItemStack original, Quote quote) {}

    private static ItemStack button(Material material, String title, String... lore) {
        ItemStack item = new ItemStack(material);
        var meta = item.getItemMeta();
        meta.setDisplayName(title);
        meta.setLore(List.of(lore));
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Confirmation holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        int slot = event.getRawSlot();
        if (slot != 11 && slot != 15) return;
        Sale sale = holder.sale;
        if (holder.used || !sale.owner().equals(player.getUniqueId())) return;
        holder.used = true;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || player.getOpenInventory().getTopInventory().getHolder() != holder) return;
            player.closeInventory();
            if (slot == 11) confirm(player, sale);
            else ui.command(player, new String[]{"menu", "systemshop"});
        });
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Confirmation) event.setCancelled(true);
    }

    private void confirm(Player player, Sale sale) {
        if (!allowed(player) || player.getInventory().getHeldItemSlot() != sale.slot()
                || !sale.original().equals(player.getInventory().getItemInMainHand())) {
            ui.community.say(player, "手持物品或交易条件已变化，请重新报价。");
            return;
        }
        Quote current = quote(player, sale.original());
        if (!sale.quote().equals(current)) {
            ui.community.say(player, "商店报价已变化，请重新打开回收。");
            return;
        }
        Economy economy = Bukkit.getServicesManager().load(Economy.class);
        if (economy == null || !economy.depositPlayer(player, current.total()).transactionSuccess()) {
            ui.community.say(player, "金币未能到账，潜影盒内容已保留。");
            return;
        }
        player.getInventory().setItemInMainHand(current.box());
        ui.community.say(player, "已出售 " + current.count() + " 件矿物，到账 " + money(current.total()) + " 金币。");
    }

    static Quote quote(Player player, ItemStack original) {
        if (original.getAmount() != 1 || !org.bukkit.Tag.SHULKER_BOXES.isTagged(original.getType())
                || !(original.getItemMeta() instanceof BlockStateMeta meta)
                || !(meta.getBlockState() instanceof ShulkerBox box)) return null;
        Inventory inventory = box.getSnapshotInventory();
        var section = EconomyShopGUIHook.getShopSection("nlk_resources");
        if (section == null || !player.hasPermission("economyshopgui.shop.nlk_resources")) return null;
        Map<Material, Integer> amounts = new EnumMap<>(Material.class);
        for (ItemStack item : inventory.getContents()) {
            if (plain(item)) amounts.merge(item.getType(), item.getAmount(), Integer::sum);
        }
        Map<Material, Double> prices = new EnumMap<>(Material.class);
        for (var entry : amounts.entrySet()) {
            ItemStack sample = new ItemStack(entry.getKey());
            var products = section.getShopItems().stream().filter(product -> product.match(sample)).toList();
            if (products.size() != 1) continue;
            var product = products.getFirst();
            int amount = entry.getValue();
            if (!EconomyShopGUIHook.isSellAble(product) || product.isDisplayItem() || product.isHidden()
                    || !product.meetsRequirements(player, true) || product.isDynamicPricing()
                    || product.getLimitedSellMode() != 0 || product.getLimitedStockMode() != 0
                    || product.isRefillStock() || product.isFixedStackSize()
                    || product.isMinSell(amount) || product.isMaxSell(amount)
                    || product.getEcoType().getType() != EconomyType.VAULT
                    || EconomyShopGUIHook.hasMultipleSellPrices(product)) continue;
            Double value = EconomyShopGUIHook.getItemSellPrice(product, sample, player, amount, 0);
            if (value != null && Double.isFinite(value) && value > 0) prices.put(entry.getKey(), value);
        }
        if (prices.isEmpty()) return null;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (plain(item) && prices.containsKey(item.getType())) inventory.clear(slot);
        }
        meta.setBlockState(box);
        ItemStack remainder = original.clone();
        remainder.setItemMeta(meta);
        int count = prices.keySet().stream().mapToInt(amounts::get).sum();
        double total = prices.values().stream().mapToDouble(Double::doubleValue).sum();
        if (!Double.isFinite(total)) return null;
        return new Quote(remainder, count, total);
    }

    private static boolean plain(ItemStack item) {
        return item != null && !item.getType().isAir() && item.getAmount() > 0
                && item.getAmount() <= item.getMaxStackSize() && item.isSimilar(new ItemStack(item.getType()));
    }

    private static String money(double amount) {
        return String.format(java.util.Locale.ROOT, "%.2f", amount);
    }
}
