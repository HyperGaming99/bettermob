package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.drop.DropEntry;
import eu.northsoft.bettermob.drop.DropRoller;
import eu.northsoft.bettermob.drop.DropTable;
import eu.northsoft.bettermob.platform.ConfigSection;
import eu.northsoft.bettermob.platform.Position;
import eu.northsoft.bettermob.util.ReloadError;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class FabricDropRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("bettermob");

    private final FabricPackScanner packScanner;
    private final FabricItemRegistry itemRegistry;
    private volatile FabricDefinitions<DropTable> active = FabricDefinitions.empty();

    public Map<String, String> fingerprints() {
        return active.fingerprints();
    }

    public FabricDropRegistry(FabricPackScanner packScanner, FabricItemRegistry itemRegistry) {
        this.packScanner = packScanner;
        this.itemRegistry = itemRegistry;
    }

    public void load() {
        apply(read(error -> LOGGER.error("Failed to load {}", error)));
    }

    FabricDefinitions<DropTable> read(Consumer<ReloadError> errors) {
        return FabricDefinitions.readFolders(packScanner, "droptables", FabricDefinitions::topLevel, FabricDropRegistry::parse, errors);
    }

    void apply(FabricDefinitions<DropTable> definitions) {
        active = definitions;
        LOGGER.info("Loaded {} BetterMob drop table(s)", definitions.values().size());
    }

    private static DropTable parse(String id, ConfigSection section, BiConsumer<String, String> fieldError) {
        if (!section.isList("Drops")) {
            fieldError.accept("Drops", "must be a list");
            return null;
        }
        List<DropEntry> entries = new ArrayList<>();
        for (String line : section.getStringList("Drops")) {
            DropEntry entry = DropEntry.parse(line);
            if (entry == null) LOGGER.warn("Drop table '{}' line invalid: {}", id, line);
            else entries.add(entry);
        }
        return new DropTable(id, Math.max(0, section.getInt("MinItems", 0)),
                section.getInt("MaxItems", Integer.MAX_VALUE), List.copyOf(entries));
    }

    public DropTable get(String id) {
        return active.get(id);
    }

    public Set<String> ids() {
        return active.values().keySet();
    }

    public Map<String, DropTable> all() {
        return active.values();
    }

    public DropRoller.RollResult roll(DropTable table) {
        return DropRoller.roll(table, this::get);
    }

    public void spawnDrop(ServerLevel level, Position pos, String itemKey, int amount) {
        if (itemKey == null || amount <= 0 || level == null || pos == null) return;

        FabricItemDefinition customItem = itemRegistry.get(itemKey);
        if (customItem != null) {
            ItemStack template = itemRegistry.create(customItem, 1);
            spawnStacks(level, pos, template, amount);
            return;
        }

        String normalized = itemKey.toLowerCase(Locale.ROOT);
        if (!normalized.contains(":")) {
            normalized = "minecraft:" + normalized;
        }
        Identifier id = Identifier.tryParse(normalized);
        if (id != null) {
            Item item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
            if (item != null && item != Items.AIR) {
                spawnStacks(level, pos, new ItemStack(item), amount);
                return;
            }
        }

        LOGGER.warn("Unresolvable drop item '{}'", itemKey);
    }

    private void spawnStacks(ServerLevel level, Position pos, ItemStack template, int amount) {
        int maxStack = Math.max(1, template.getMaxStackSize());
        while (amount > 0) {
            int count = Math.min(amount, maxStack);
            ItemStack stack = template.copyWithCount(count);
            ItemEntity entity = new ItemEntity(level, pos.x(), pos.y(), pos.z(), stack);
            level.addFreshEntity(entity);
            amount -= count;
        }
    }
}
