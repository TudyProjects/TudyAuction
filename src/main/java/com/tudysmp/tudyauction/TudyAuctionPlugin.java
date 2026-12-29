package com.tudysmp.tudyauction;

import com.tudysmp.tudyauction.storage.StorageFactory;
import com.tudysmp.tudyauction.storage.StorageProvider;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@SuppressWarnings("UnstableApiUsage")
public final class TudyAuctionPlugin extends JavaPlugin implements TabExecutor, Listener {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final DecimalFormat FMT = new DecimalFormat("#,##0.##");
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private static final java.time.format.DateTimeFormatter DATE_FMT =
            java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(java.time.ZoneId.systemDefault());

    public enum SortMode {
        RECENT("En Yeni"),
        LOWEST("En Ucuz"),
        HIGHEST("En Pahalı");

        private final String label;
        SortMode(String label) { this.label = label; }
        public String label() { return label; }
        public SortMode next() {
            SortMode[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum ViewMode {
        ALL,
        MINE,
        CLAIMS
    }

    private static final class ShulkerPreviewHolder implements InventoryHolder {
        final ViewMode returnView;
        final int returnPage;
        final SortMode returnSort;
        final String returnSearch;
        Inventory inventory;

        ShulkerPreviewHolder(ViewMode returnView, int returnPage, SortMode returnSort, String returnSearch) {
            this.returnView = returnView;
            this.returnPage = returnPage;
            this.returnSort = returnSort;
            this.returnSearch = returnSearch;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private static final class AuctionHolder implements InventoryHolder {
        final ViewMode viewMode;
        final int page;
        final SortMode sortMode;
        final String searchQuery;
        final Map<Integer, Long> slotIds = new HashMap<>();
        Inventory inventory;

        AuctionHolder(ViewMode viewMode, int page, SortMode sortMode, String searchQuery) {
            this.viewMode = viewMode;
            this.page = page;
            this.sortMode = sortMode;
            this.searchQuery = searchQuery;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private StorageProvider storageProvider;
    private YamlConfiguration messagesConfig;
    private final Map<Long, StorageProvider.Listing> listings = new ConcurrentHashMap<>();
    private final Map<Long, StorageProvider.ClaimItem> claims = new ConcurrentHashMap<>();
    private final Map<Long, StorageProvider.PurchaseRecord> history = new ConcurrentHashMap<>();

    private Object economyProvider;
    private Method getBalanceMethod;
    private Method withdrawMethod;
    private Method depositMethod;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
        reloadMessages();
        setupEconomy();

        this.storageProvider = StorageFactory.create(this, "data/tudyauction.db");
        storageProvider.init().thenRun(() -> {
            storageProvider.loadListings().thenAccept(list -> {
                for (StorageProvider.Listing l : list) listings.put(l.id(), l);
            });
            storageProvider.loadClaims().thenAccept(list -> {
                for (StorageProvider.ClaimItem c : list) claims.put(c.id(), c);
            });
            storageProvider.loadHistory().thenAccept(list -> {
                for (StorageProvider.PurchaseRecord h : list) history.put(h.id(), h);
            });
        });

        getServer().getPluginManager().registerEvents(this, this);

        for (String cmdName : List.of("ah", "tudyauction")) {
            PluginCommand cmd = getCommand(cmdName);
            if (cmd != null) {
                cmd.setExecutor(this);
                cmd.setTabCompleter(this);
            }
        }

                new com.tudysmp.tudyauction.util.UpdateChecker(this).checkAsync();
getComponentLogger().info(Component.text("TudyAuction başarıyla yüklendi! (Depolama: SQLite)", NamedTextColor.AQUA));
    }

    @Override
    public void onDisable() {
        if (storageProvider != null) {
            storageProvider.shutdown();
        }
    }

    private void reloadMessages() {
        ensureLocaleFile("en");
        ensureLocaleFile("tr");
        String locale = getConfig().getString("locale", "en").trim().toLowerCase(Locale.ROOT);
        Path path = getDataPath().resolve("locale").resolve("messages_" + locale + ".yml");
        if (!Files.isRegularFile(path)) {
            path = getDataPath().resolve("locale").resolve("messages_en.yml");
        }
        this.messagesConfig = YamlConfiguration.loadConfiguration(path.toFile());
    }

    private void ensureLocaleFile(String code) {
        String resource = "locale/messages_" + code + ".yml";
        Path path = getDataPath().resolve("locale").resolve("messages_" + code + ".yml");
        if (!Files.isRegularFile(path)) {
            try {
                if (getResource(resource) != null) {
                    saveResource(resource, false);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void setupEconomy() {
        try {
            Class<?> eco = Class.forName("net.milkbowl.vault.economy.Economy");
            RegisteredServiceProvider<?> rsp = Bukkit.getServicesManager().getRegistration(eco);
            if (rsp != null) {
                this.economyProvider = rsp.getProvider();
                this.getBalanceMethod = eco.getMethod("getBalance", OfflinePlayer.class);
                this.withdrawMethod = eco.getMethod("withdrawPlayer", OfflinePlayer.class, double.class);
                this.depositMethod = eco.getMethod("depositPlayer", OfflinePlayer.class, double.class);
            }
        } catch (ClassNotFoundException | NoSuchMethodException ignored) {
        }
    }

    private double getBalance(OfflinePlayer p) {
        if (economyProvider == null) setupEconomy();
        if (economyProvider == null || getBalanceMethod == null) return 0.0;
        try {
            Object res = getBalanceMethod.invoke(economyProvider, p);
            return res instanceof Number n ? n.doubleValue() : 0.0;
        } catch (ReflectiveOperationException ignored) {
            return 0.0;
        }
    }

    private boolean withdraw(OfflinePlayer p, double amount) {
        if (economyProvider == null) setupEconomy();
        if (economyProvider == null || withdrawMethod == null || getBalance(p) < amount) return false;
        try {
            withdrawMethod.invoke(economyProvider, p, amount);
            return true;
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    private void deposit(OfflinePlayer p, double amount) {
        if (economyProvider == null) setupEconomy();
        if (economyProvider == null || depositMethod == null || amount <= 0.0) return;
        try {
            depositMethod.invoke(economyProvider, p, amount);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private void openAuctionGui(Player player, ViewMode viewMode, int requestedPage, SortMode sortMode, String searchQuery) {
        int perPage = 45;
        String lowerQuery = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);

        List<StorageProvider.Listing> shownListings = new ArrayList<>();
        List<StorageProvider.PurchaseRecord> shownHistory = new ArrayList<>();

        if (viewMode == ViewMode.CLAIMS) {
            for (StorageProvider.PurchaseRecord h : history.values()) {
                if (h.buyerId().equals(player.getUniqueId())) shownHistory.add(h);
            }
            shownHistory.sort(Comparator.comparingLong(StorageProvider.PurchaseRecord::purchasedAt).reversed());
        } else {
            for (StorageProvider.Listing l : listings.values()) {
                if (viewMode == ViewMode.MINE && !l.sellerId().equals(player.getUniqueId())) continue;
                if (!lowerQuery.isEmpty()
                        && !l.itemName().toLowerCase(Locale.ROOT).contains(lowerQuery)
                        && !l.material().toLowerCase(Locale.ROOT).contains(lowerQuery)
                        && !l.sellerName().toLowerCase(Locale.ROOT).contains(lowerQuery)) {
                    continue;
                }
                shownListings.add(l);
            }
            switch (sortMode) {
                case RECENT -> shownListings.sort(Comparator.comparingLong(StorageProvider.Listing::createdAt).reversed());
                case LOWEST -> shownListings.sort(Comparator.comparingDouble(StorageProvider.Listing::price));
                case HIGHEST -> shownListings.sort(Comparator.comparingDouble(StorageProvider.Listing::price).reversed());
            }
        }

        int totalItems = viewMode == ViewMode.CLAIMS ? shownHistory.size() : shownListings.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / perPage));
        int page = Math.max(0, Math.min(requestedPage, totalPages - 1));

        String titleText = switch (viewMode) {
            case ALL -> lowerQuery.isEmpty()
                    ? "<gray>ɪʜᴀʟᴇ ᴘᴀᴢᴀʀɪ (" + (page + 1) + ")</gray>"
                    : "<gray>ɪʜᴀʟᴇ · <aqua>" + searchQuery + "</aqua> (" + (page + 1) + ")</gray>";
            case MINE -> "<gray>ɪʟᴀɴʟᴀʀɪᴍ (" + (page + 1) + ")</gray>";
            case CLAIMS -> "<gray>ꜱᴀᴛɪɴ ᴀʟᴍᴀ ɢᴇçᴍɪşɪ (" + (page + 1) + ")</gray>";
        };

        AuctionHolder holder = new AuctionHolder(viewMode, page, sortMode, searchQuery);
        Inventory inv = Bukkit.createInventory(holder, 54, MM.deserialize(titleText));
        holder.inventory = inv;

        int start = page * perPage;
        int end = Math.min(totalItems, start + perPage);

        if (viewMode == ViewMode.CLAIMS) {
            if (shownHistory.isEmpty()) {
                inv.setItem(22, createItem(Material.BARRIER, "<gray>Satın alma geçmişi boş</gray>",
                        List.of("<gray>Henüz ihaleden eşya satın almadın.</gray>")));
            } else {
                for (int i = start; i < end; i++) {
                    int slot = i - start;
                    StorageProvider.PurchaseRecord rec = shownHistory.get(i);
                    ItemStack stack = ItemStack.deserializeBytes(rec.itemBytes());
                    String dateStr = DATE_FMT.format(java.time.Instant.ofEpochMilli(rec.purchasedAt()));
                    appendLore(stack, List.of(
                            "",
                            "<gray>Fiyat: <aqua>$" + formatShort(rec.price()) + "</aqua></gray>",
                            "<gray>Satıcı: <white>" + rec.sellerName() + "</white></gray>",
                            "<gray>Tarih: <white>" + dateStr + "</white></gray>"
                    ));
                    inv.setItem(slot, stack);
                }
            }
        } else {
            for (int i = start; i < end; i++) {
                int slot = i - start;
                StorageProvider.Listing listing = shownListings.get(i);
                ItemStack stack = ItemStack.deserializeBytes(listing.itemBytes());
                List<String> extraLore = new ArrayList<>();
                extraLore.add("");
                extraLore.add("<gray>Fiyat: <aqua>$" + formatShort(listing.price()) + "</aqua></gray>");
                extraLore.add("<gray>Satıcı: <white>" + listing.sellerName() + "</white></gray>");
                extraLore.add(viewMode == ViewMode.MINE
                        ? "<red>İlanı kaldırmak için tıkla</red>"
                        : "<aqua>Satın almak için tıkla</aqua>");
                if (extractShulkerContents(stack) != null) {
                    extraLore.add("<gray>Sağ Tık: <aqua>Shulker içeriğini önizle</aqua></gray>");
                }
                appendLore(stack, extraLore);
                inv.setItem(slot, stack);
                holder.slotIds.put(slot, listing.id());
            }
        }

        // Bottom control bar (slots 45..53)
        ItemStack filler = createItem(Material.GRAY_STAINED_GLASS_PANE, "", List.of());
        for (int s = 45; s < 54; s++) inv.setItem(s, filler);

        if (page > 0) {
            inv.setItem(45, createItem(Material.ARROW, "<white>← Önceki Sayfa</white>", List.of()));
        }

        List<String> filterLore = new ArrayList<>();
        filterLore.add("<gray>Değiştirmek için tıkla</gray>");
        filterLore.add("");
        for (SortMode m : SortMode.values()) {
            filterLore.add(m == sortMode ? "<aqua>• " + m.label() + "</aqua>" : "<gray>• " + m.label() + "</gray>");
        }
        inv.setItem(47, createItem(Material.HOPPER, "<white>Filtrele</white>", filterLore));
        inv.setItem(48, createItem(Material.OAK_SIGN, "<white>Eşya Ara</white>",
                List.of(lowerQuery.isEmpty() ? "<gray>Eşya aramak için tıkla</gray>" : "<gray>Arama: <aqua>" + searchQuery + "</aqua></gray>")));
        inv.setItem(49, createItem(Material.CHEST,
                viewMode == ViewMode.MINE ? "<aqua>İhale Pazarına Dön</aqua>" : "<white>İlanlarım</white>",
                List.of("<gray>Kendi aktif ilanlarını görüntüle</gray>")));

        long historyCount = history.values().stream().filter(h -> h.buyerId().equals(player.getUniqueId())).count();
        inv.setItem(50, createItem(Material.ENDER_CHEST,
                viewMode == ViewMode.CLAIMS ? "<aqua>İhale Pazarına Dön</aqua>" : "<white>Satın Alma Geçmişi</white>",
                List.of("<gray>Toplam satın alma: <aqua>" + historyCount + "</aqua></gray>")));

        if (page + 1 < totalPages) {
            inv.setItem(53, createItem(Material.ARROW, "<white>Sonraki Sayfa →</white>", List.of()));
        }

        player.openInventory(inv);
    }

    private void openBuyConfirmDialog(Player buyer, StorageProvider.Listing listing) {
        ItemStack preview = ItemStack.deserializeBytes(listing.itemBytes());
        long listingId = listing.id();

        ActionButton noBtn = ActionButton.builder(MM.deserialize(messagesConfig.getString("dialog.no-button", "<red>No</red>")))
                .width(140)
                .action(DialogAction.customClick((view, aud) -> {
                    if (aud instanceof Player p) {
                        p.getScheduler().run(this, t -> {
                            p.closeDialog();
                            openAuctionGui(p, ViewMode.ALL, 0, SortMode.RECENT, null);
                        }, null);
                    }
                }, ClickCallback.Options.builder().uses(1).build()))
                .build();

        ActionButton yesBtn = ActionButton.builder(MM.deserialize(messagesConfig.getString("dialog.yes-button", "<green>Yes</green>")))
                .width(140)
                .action(DialogAction.customClick((view, aud) -> {
                    if (aud instanceof Player p) {
                        p.getScheduler().run(this, t -> {
                            p.closeDialog();
                            completePurchase(p, listingId);
                        }, null);
                    }
                }, ClickCallback.Options.builder().uses(1).build()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(MM.deserialize(messagesConfig.getString("dialog.confirm-buy-title", "<white>ᴄᴏɴꜰɪʀᴍ ᴘᴜʀᴄʜᴀꜱᴇ</white>")))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(List.of(
                                DialogBody.item(preview)
                                        .description(DialogBody.plainMessage(
                                                Component.text("$ ", NamedTextColor.AQUA)
                                                        .append(Component.text(formatShort(listing.price()), NamedTextColor.WHITE))
                                        ))
                                        .showTooltip(true)
                                        .showDecorations(true)
                                        .build()
                        ))
                        .build())
                .type(DialogType.confirmation(yesBtn, noBtn))
        );
        buyer.showDialog(dialog);
    }

    private void openSellConfirmDialog(Player seller, ItemStack handSnapshot, double price) {
        ActionButton yesBtn = ActionButton.builder(MM.deserialize(messagesConfig.getString("dialog.yes-button", "<green>Yes</green>")))
                .width(140)
                .action(DialogAction.customClick((view, aud) -> {
                    if (aud instanceof Player p) {
                        p.getScheduler().run(this, t -> {
                            p.closeDialog();
                            ItemStack currentHand = p.getInventory().getItemInMainHand();
                            if (currentHand.getType().isAir() || !currentHand.isSimilar(handSnapshot) || currentHand.getAmount() < handSnapshot.getAmount()) {
                                send(p, "no-item");
                                return;
                            }
                            performSell(p, handSnapshot, price);
                        }, null);
                    }
                }, ClickCallback.Options.builder().uses(1).build()))
                .build();

        ActionButton noBtn = ActionButton.builder(MM.deserialize(messagesConfig.getString("dialog.no-button", "<red>No</red>")))
                .width(140)
                .action(DialogAction.customClick((view, aud) -> {
                    if (aud instanceof Player p) {
                        p.getScheduler().run(this, t -> p.closeDialog(), null);
                    }
                }, ClickCallback.Options.builder().uses(1).build()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(MM.deserialize(messagesConfig.getString("dialog.confirm-sell-title", "<white>ᴄᴏɴꜰɪʀᴍ ʟɪꜱᴛɪɴɢ</white>")))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.NONE)
                        .body(List.of(
                                DialogBody.item(handSnapshot)
                                        .description(DialogBody.plainMessage(
                                                Component.text("$ ", NamedTextColor.AQUA)
                                                        .append(Component.text(formatShort(price), NamedTextColor.WHITE))
                                        ))
                                        .showTooltip(true)
                                        .showDecorations(true)
                                        .build()
                        ))
                        .build())
                .type(DialogType.confirmation(yesBtn, noBtn))
        );
        seller.showDialog(dialog);
    }

    private int getMaxListings(Player player) {
        if (player.hasPermission("tudyauction.limit.unlimited")) {
            return Integer.MAX_VALUE;
        }
        int max = getConfig().getInt("auction.max-listings-per-player", 5);
        String prefix = "tudyauction.limit.";
        for (org.bukkit.permissions.PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            if (!info.getValue()) continue;
            String perm = info.getPermission().toLowerCase(Locale.ROOT);
            if (perm.startsWith(prefix)) {
                try {
                    max = Math.max(max, Integer.parseInt(perm.substring(prefix.length())));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return max;
    }

    private void performSell(Player player, ItemStack expectedHand, double price) {
        int max = getMaxListings(player);
        long owned = listings.values().stream().filter(l -> l.sellerId().equals(player.getUniqueId())).count();
        if (owned >= max) {
            send(player, "limit-reached", Placeholder.unparsed("max", String.valueOf(max)));
            return;
        }

        ItemStack toSell = expectedHand.clone();
        player.getInventory().setItemInMainHand(null);

        String itemName = resolveItemName(toSell);
        byte[] bytes = toSell.serializeAsBytes();
        long now = System.currentTimeMillis();
        StorageProvider.Listing draft = new StorageProvider.Listing(
                0L, player.getUniqueId(), player.getName(), bytes, itemName,
                toSell.getType().name(), toSell.getAmount(), price, now
        );

        storageProvider.insertListing(draft).thenAccept(id -> {
            if (id > 0) {
                StorageProvider.Listing saved = new StorageProvider.Listing(
                        id, draft.sellerId(), draft.sellerName(), draft.itemBytes(), draft.itemName(),
                        draft.material(), draft.amount(), draft.price(), draft.createdAt()
                );
                listings.put(id, saved);
            }
        });

        String formattedPrice = formatShort(price);
        send(player, "listed-self",
                Placeholder.unparsed("amount", String.valueOf(toSell.getAmount())),
                Placeholder.unparsed("item", itemName),
                Placeholder.unparsed("price", formattedPrice));

        if (getConfig().getBoolean("auction.broadcast-new-listing", true)) {
            String rawBroadcast = messagesConfig.getString("messages.listed-broadcast.text",
                    "<white><seller></white> <gray><white><amount>x <item></white> eşyasını <aqua>$<price></aqua> fiyatına satışa koydu. (<white>/ihale <seller></white>)</gray>");
            Component clickableBroadcast = MM.deserialize(rawBroadcast,
                            Placeholder.unparsed("seller", player.getName()),
                            Placeholder.unparsed("amount", String.valueOf(toSell.getAmount())),
                            Placeholder.unparsed("item", itemName),
                            Placeholder.unparsed("price", formattedPrice))
                    .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/ihale " + player.getName()))
                    .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(
                            Component.text(player.getName() + " oyuncusunun ihalelerini görüntülemek için tıkla", NamedTextColor.GRAY)
                    ));
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!isSettingEnabled("isAuctionAlertsEnabled", online.getUniqueId(), true)) {
                    continue;
                }
                online.sendMessage(clickableBroadcast);
            }
        }
    }

    private boolean isSettingEnabled(String methodName, UUID uuid, boolean fallback) {
        org.bukkit.plugin.Plugin settings = Bukkit.getPluginManager().getPlugin("TudySettings");
        if (settings == null || !settings.isEnabled()) {
            return fallback;
        }
        try {
            Method m = settings.getClass().getMethod(methodName, UUID.class);
            Object res = m.invoke(settings, uuid);
            return res instanceof Boolean b ? b : fallback;
        } catch (ReflectiveOperationException ignored) {
            return fallback;
        }
    }

    private void completePurchase(Player buyer, long listingId) {
        StorageProvider.Listing listing = listings.get(listingId);
        if (listing == null) {
            send(buyer, "already-sold");
            return;
        }
        if (listing.sellerId().equals(buyer.getUniqueId())) {
            send(buyer, "cannot-buy-own");
            return;
        }
        if (getBalance(buyer) < listing.price()) {
            send(buyer, "insufficient-funds");
            return;
        }
        // Atomically claim the listing so two buyers cannot buy the same item
        StorageProvider.Listing removed = listings.remove(listingId);
        if (removed == null) {
            send(buyer, "already-sold");
            return;
        }
        if (!withdraw(buyer, removed.price())) {
            listings.put(listingId, removed);
            send(buyer, "insufficient-funds");
            return;
        }

        storageProvider.deleteListing(listingId);
        deposit(Bukkit.getOfflinePlayer(removed.sellerId()), removed.price());

        ItemStack item = ItemStack.deserializeBytes(removed.itemBytes());
        Map<Integer, ItemStack> overflow = buyer.getInventory().addItem(item);
        for (ItemStack leftover : overflow.values()) {
            buyer.getWorld().dropItemNaturally(buyer.getLocation(), leftover);
        }

        long purchasedAt = System.currentTimeMillis();
        StorageProvider.PurchaseRecord recDraft = new StorageProvider.PurchaseRecord(
                0L, buyer.getUniqueId(), buyer.getName(), removed.sellerName(),
                removed.itemBytes(), removed.itemName(), removed.amount(), removed.price(), purchasedAt
        );
        storageProvider.insertHistory(recDraft).thenAccept(hid -> {
            if (hid > 0) {
                history.put(hid, new StorageProvider.PurchaseRecord(
                        hid, recDraft.buyerId(), recDraft.buyerName(), recDraft.sellerName(),
                        recDraft.itemBytes(), recDraft.itemName(), recDraft.amount(), recDraft.price(), recDraft.purchasedAt()
                ));
            }
        });

        String formattedPrice = formatShort(removed.price());
        send(buyer, "bought-buyer",
                Placeholder.unparsed("amount", String.valueOf(removed.amount())),
                Placeholder.unparsed("item", removed.itemName()),
                Placeholder.unparsed("price", formattedPrice));

        Player onlineSeller = Bukkit.getPlayer(removed.sellerId());
        if (onlineSeller != null && onlineSeller.isOnline()) {
            send(onlineSeller, "bought-seller",
                    Placeholder.unparsed("buyer", buyer.getName()),
                    Placeholder.unparsed("amount", String.valueOf(removed.amount())),
                    Placeholder.unparsed("item", removed.itemName()),
                    Placeholder.unparsed("price", formattedPrice));
        }
    }

    private void openSearchDialog(Player player, SortMode sortMode) {
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(MM.deserialize(messagesConfig.getString("dialog.search-title", "<aqua>ꜱᴇᴀʀᴄʜ ᴀᴜᴄᴛɪᴏɴ</aqua>")))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .inputs(List.of(DialogInput.text("query", MM.deserialize(messagesConfig.getString("dialog.search-input", "<white>Item Name</white>")))
                                .width(200).maxLength(32).build()))
                        .build())
                .type(DialogType.confirmation(
                        ActionButton.builder(MM.deserialize(messagesConfig.getString("dialog.search-button", "<green>Search</green>"))).width(120)
                                .action(DialogAction.customClick((view, aud) -> {
                                    if (aud instanceof Player p) {
                                        String q = view.getText("query");
                                        p.getScheduler().run(this, t -> openAuctionGui(p, ViewMode.ALL, 0, sortMode, q), null);
                                    }
                                }, ClickCallback.Options.builder().uses(1).build())).build(),
                        ActionButton.builder(MM.deserialize(messagesConfig.getString("dialog.cancel-button", "<red>Cancel</red>"))).width(120)
                                .action(DialogAction.customClick((view, aud) -> {
                                    if (aud instanceof Player p) {
                                        p.getScheduler().run(this, t -> openAuctionGui(p, ViewMode.ALL, 0, sortMode, null), null);
                                    }
                                }, ClickCallback.Options.builder().uses(1).build())).build()
                ))
        );
        player.showDialog(dialog);
    }

    private ItemStack[] extractShulkerContents(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return null;
        if (!(stack.getItemMeta() instanceof org.bukkit.inventory.meta.BlockStateMeta bsm)) return null;
        if (!(bsm.getBlockState() instanceof org.bukkit.block.ShulkerBox shulker)) return null;
        ItemStack[] contents = shulker.getInventory().getContents();
        boolean hasAny = false;
        for (ItemStack c : contents) {
            if (c != null && !c.getType().isAir()) {
                hasAny = true;
                break;
            }
        }
        return hasAny ? contents : null;
    }

    private void openShulkerPreview(Player player, ItemStack[] contents, AuctionHolder origin) {
        ShulkerPreviewHolder previewHolder = new ShulkerPreviewHolder(
                origin.viewMode, origin.page, origin.sortMode, origin.searchQuery
        );
        Inventory inv = Bukkit.createInventory(previewHolder, 27, Component.text("ꜱʜᴜʟᴋᴇʀ öɴɪᴢʟᴇᴍᴇ", NamedTextColor.DARK_GRAY));
        previewHolder.inventory = inv;
        for (int i = 0; i < Math.min(27, contents.length); i++) {
            if (contents[i] != null && !contents[i].getType().isAir()) {
                inv.setItem(i, contents[i].clone());
            }
        }
        player.openInventory(inv);
    }

    @EventHandler
    public void onPreviewClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof ShulkerPreviewHolder ph)) return;
        if (!(event.getPlayer() instanceof Player player)) return;
        player.getScheduler().runDelayed(this, t -> {
            if (player.isOnline()) {
                openAuctionGui(player, ph.returnView, ph.returnPage, ph.returnSort, ph.returnSearch);
            }
        }, null, 1L);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        InventoryHolder h = event.getInventory().getHolder();
        if (h instanceof AuctionHolder || h instanceof ShulkerPreviewHolder) event.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        InventoryHolder h = event.getInventory().getHolder();
        if (h instanceof ShulkerPreviewHolder) {
            event.setCancelled(true);
            return;
        }
        if (!(h instanceof AuctionHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (event.getClickedInventory() == null || !event.getClickedInventory().equals(event.getInventory())) return;

        int slot = event.getSlot();
        if (slot >= 0 && slot < 45 && event.isRightClick()) {
            ItemStack clickedItem = event.getCurrentItem();
            ItemStack[] shulkerContents = extractShulkerContents(clickedItem);
            if (shulkerContents != null) {
                openShulkerPreview(player, shulkerContents, holder);
                return;
            }
        }
        if (slot == 45 && holder.page > 0) {
            openAuctionGui(player, holder.viewMode, holder.page - 1, holder.sortMode, holder.searchQuery);
        } else if (slot == 47) {
            openAuctionGui(player, holder.viewMode, 0, holder.sortMode.next(), holder.searchQuery);
        } else if (slot == 48) {
            player.closeInventory();
            openSearchDialog(player, holder.sortMode);
        } else if (slot == 49) {
            ViewMode next = holder.viewMode == ViewMode.MINE ? ViewMode.ALL : ViewMode.MINE;
            openAuctionGui(player, next, 0, holder.sortMode, null);
        } else if (slot == 50) {
            ViewMode next = holder.viewMode == ViewMode.CLAIMS ? ViewMode.ALL : ViewMode.CLAIMS;
            openAuctionGui(player, next, 0, holder.sortMode, null);
        } else if (slot == 53) {
            openAuctionGui(player, holder.viewMode, holder.page + 1, holder.sortMode, holder.searchQuery);
        } else if (holder.slotIds.containsKey(slot)) {
            long id = holder.slotIds.get(slot);
            if (holder.viewMode == ViewMode.CLAIMS) {
                StorageProvider.ClaimItem claim = claims.remove(id);
                if (claim != null) {
                    storageProvider.deleteClaim(id);
                    ItemStack item = ItemStack.deserializeBytes(claim.itemBytes());
                    Map<Integer, ItemStack> overflow = player.getInventory().addItem(item);
                    for (ItemStack drop : overflow.values()) {
                        player.getWorld().dropItemNaturally(player.getLocation(), drop);
                    }
                    send(player, "claimed-item");
                    openAuctionGui(player, ViewMode.CLAIMS, holder.page, holder.sortMode, null);
                }
            } else if (holder.viewMode == ViewMode.MINE) {
                StorageProvider.Listing removed = listings.remove(id);
                if (removed != null) {
                    storageProvider.deleteListing(id);
                    ItemStack item = ItemStack.deserializeBytes(removed.itemBytes());
                    Map<Integer, ItemStack> overflow = player.getInventory().addItem(item);
                    for (ItemStack drop : overflow.values()) {
                        player.getWorld().dropItemNaturally(player.getLocation(), drop);
                    }
                    send(player, "listing-cancelled");
                    openAuctionGui(player, ViewMode.MINE, holder.page, holder.sortMode, null);
                }
            } else {
                StorageProvider.Listing listing = listings.get(id);
                if (listing == null) {
                    send(player, "already-sold");
                    openAuctionGui(player, ViewMode.ALL, holder.page, holder.sortMode, holder.searchQuery);
                    return;
                }
                if (listing.sellerId().equals(player.getUniqueId())) {
                    send(player, "cannot-buy-own");
                    return;
                }
                player.closeInventory();
                if (isSettingEnabled("isAuctionQuickBuy", player.getUniqueId(), false)) {
                    completePurchase(player, listing.id());
                } else {
                    openBuyConfirmDialog(player, listing);
                }
            }
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if ("tudyauction".equalsIgnoreCase(command.getName())) {
            if (!sender.hasPermission("tudyauction.admin")) {
                send(sender, "no-permission");
                return true;
            }
            if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
                reloadConfig();
                reloadMessages();
                send(sender, "reloaded");
                return true;
            }
            sender.sendMessage(MM.deserialize("<gray>Kullanım: <white>/tudyauction reload</white></gray>"));
            return true;
        }

        if (!(sender instanceof Player player)) {
            send(sender, "only-players");
            return true;
        }

        if (args.length == 0) {
            openAuctionGui(player, ViewMode.ALL, 0, SortMode.RECENT, null);
            return true;
        }

        if (args[0].equalsIgnoreCase("sell") || args[0].equalsIgnoreCase("sat")) {
            if (args.length < 2) {
                send(player, "invalid-price");
                return true;
            }
            ItemStack hand = player.getInventory().getItemInMainHand();
            if (hand.getType().isAir()) {
                send(player, "no-item");
                return true;
            }
            double price = parseAmount(args[1]);
            double min = getConfig().getDouble("auction.min-price", 1.0);
            if (Double.isNaN(price) || Double.isInfinite(price) || price < min) {
                send(player, "invalid-price");
                return true;
            }
            int max = getMaxListings(player);
            long owned = listings.values().stream().filter(l -> l.sellerId().equals(player.getUniqueId())).count();
            if (owned >= max) {
                send(player, "limit-reached", Placeholder.unparsed("max", String.valueOf(max)));
                return true;
            }

            if (isSettingEnabled("isAuctionQuickSell", player.getUniqueId(), false)) {
                performSell(player, hand.clone(), price);
            } else {
                openSellConfirmDialog(player, hand.clone(), price);
            }
            return true;
        }

        // /ah <search>
        String query = String.join(" ", args);
        openAuctionGui(player, ViewMode.ALL, 0, SortMode.RECENT, query);
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if ("tudyauction".equalsIgnoreCase(command.getName())) {
            return args.length == 1 && sender.hasPermission("tudyauction.admin") ? List.of("reload") : List.of();
        }
        if (args.length == 1) {
            return List.of("sat", "sell", "diamond", "netherite", "elytra");
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("sat") || args[0].equalsIgnoreCase("sell"))) {
            return List.of("100", "1k", "10k", "100k", "1m");
        }
        return List.of();
    }

    private String resolveItemName(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName() && meta.displayName() != null) {
            String plain = PLAIN.serialize(meta.displayName()).trim();
            if (!plain.isEmpty()) return plain;
        }
        String[] parts = item.getType().name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(' ');
            if (!parts[i].isEmpty()) sb.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
        }
        return sb.toString();
    }

    private void appendLore(ItemStack stack, List<String> extra) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return;
        List<Component> lore = meta.hasLore() && meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        for (String line : extra) {
            lore.add(line.isEmpty() ? Component.empty() : MM.deserialize(line).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lore);
        stack.setItemMeta(meta);
    }

    private ItemStack createItem(Material mat, String name, List<String> loreRaw) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(name.isEmpty() ? Component.empty() : MM.deserialize(name).decoration(TextDecoration.ITALIC, false));
            if (!loreRaw.isEmpty()) {
                List<Component> lore = new ArrayList<>();
                for (String line : loreRaw) lore.add(MM.deserialize(line).decoration(TextDecoration.ITALIC, false));
                meta.lore(lore);
            }
            meta.addItemFlags(ItemFlag.values());
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private double parseAmount(String raw) {
        if (raw == null || raw.isBlank()) return -1.0;
        String s = raw.trim().toLowerCase(Locale.ROOT).replace(",", "");
        double mult = 1.0;
        if (s.endsWith("t")) { mult = 1_000_000_000_000.0; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("b")) { mult = 1_000_000_000.0; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("m")) { mult = 1_000_000.0; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("k")) { mult = 1_000.0; s = s.substring(0, s.length() - 1); }
        try { return Double.parseDouble(s) * mult; } catch (NumberFormatException ex) { return -1.0; }
    }

    private String formatShort(double amount) {
        if (amount >= 1_000_000_000_000.0) return FMT.format(amount / 1_000_000_000_000.0) + "T";
        if (amount >= 1_000_000_000.0) return FMT.format(amount / 1_000_000_000.0) + "B";
        if (amount >= 1_000_000.0) return FMT.format(amount / 1_000_000.0) + "M";
        if (amount >= 1_000.0) return FMT.format(amount / 1_000.0) + "K";
        return FMT.format(amount);
    }

    private void send(CommandSender sender, String key, TagResolver... resolvers) {
        String base = "messages." + key;
        String type = messagesConfig.getString(base + ".type", "CHAT").trim().toUpperCase(Locale.ROOT);
        String textRaw = messagesConfig.getString(base + ".text", "");
        if (textRaw == null || textRaw.isBlank()) return;
        Component comp = MM.deserialize(textRaw, resolvers);
        if (!(sender instanceof Player player)) {
            sender.sendMessage(comp);
            return;
        }
        switch (type) {
            case "ACTIONBAR" -> player.sendActionBar(comp);
            case "TITLE" -> {
                String sub = messagesConfig.getString(base + ".subtitle", "");
                player.showTitle(Title.title(comp, MM.deserialize(sub != null ? sub : "", resolvers),
                        Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(300))));
            }
            default -> player.sendMessage(comp);
        }
    }
}
