package eu.northsoft.bettermob.fabric;

import eu.northsoft.bettermob.mob.ExtraTriggers;
import eu.northsoft.bettermob.mob.MobDefinition;
import eu.northsoft.bettermob.platform.ConfigSection;
import eu.northsoft.bettermob.util.ReloadError;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.CustomModelDataComponent;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class FabricItemRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("bettermob");

    private final FabricPackScanner packScanner;
    private volatile FabricDefinitions<FabricItemDefinition> active = FabricDefinitions.empty();

    public Map<String, String> fingerprints() {
        return active.fingerprints();
    }

    public FabricItemRegistry(FabricPackScanner packScanner) {
        this.packScanner = packScanner;
    }

    public void load() {
        apply(read(error -> LOGGER.error("Failed to load {}", error)));
    }

    FabricDefinitions<FabricItemDefinition> read(Consumer<ReloadError> errors) {
        return FabricDefinitions.readFolders(packScanner, "items", FabricDefinitions::topLevel, FabricItemRegistry::parse, errors);
    }

    void apply(FabricDefinitions<FabricItemDefinition> definitions) {
        active = definitions;
        LOGGER.info("Loaded {} BetterMob item definition(s)", definitions.values().size());
    }

    public FabricItemDefinition get(String id) {
        return active.get(id);
    }

    public Set<String> ids() {
        return active.values().keySet();
    }

    public Map<String, FabricItemDefinition> all() {
        return active.values();
    }

    public FabricItemDefinition definitionOf(ItemStack stack) {
        String id = idOf(stack);
        return id == null ? null : get(id);
    }

    public String idOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        NbtComponent customData = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (customData == null) return null;
        var nbt = customData.copyNbt();
        return nbt.getString("bettermob:item_id").orElse(null);
    }

    public ItemStack create(FabricItemDefinition def, int amount) {
        ItemStack stack = new ItemStack(def.item(), Math.max(1, amount));

        if (def.displayName() != null && !def.displayName().isBlank()) {
            stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal(def.displayName().replace('&', '§')));
        }

        if (def.lore() != null && !def.lore().isEmpty()) {
            List<Text> lines = def.lore().stream()
                    .map(l -> (Text) Text.literal(l.replace('&', '§')))
                    .toList();
            stack.set(DataComponentTypes.LORE, new LoreComponent(lines));
        }

        if (def.model() >= 0) {
            stack.set(DataComponentTypes.CUSTOM_MODEL_DATA,
                    new CustomModelDataComponent(List.of((float) def.model()), List.of(), List.of(), List.of()));
        }

        NbtComponent.set(DataComponentTypes.CUSTOM_DATA, stack, nbt -> nbt.putString("bettermob:item_id", def.id()));
        return stack;
    }

    private static FabricItemDefinition parse(String id, ConfigSection section, BiConsumer<String, String> fieldError) {
        if (!section.contains("Id")) return null;
        String rawMaterial = section.getString("Id", "");
        if (rawMaterial == null || rawMaterial.isBlank()) {
            fieldError.accept("Id", "must not be empty");
            return null;
        }

        String normalized = rawMaterial.toLowerCase(Locale.ROOT);
        if (!normalized.contains(":")) {
            normalized = "minecraft:" + normalized;
        }

        Identifier itemId = Identifier.tryParse(normalized);
        if (itemId == null) {
            fieldError.accept("Id", "invalid identifier '" + rawMaterial + "'");
            return null;
        }

        Item item = Registries.ITEM.getOptionalValue(itemId).orElse(null);
        if (item == null || item == Items.AIR) {
            fieldError.accept("Id", "unknown item '" + rawMaterial + "'");
            return null;
        }

        List<MobDefinition.SkillTrigger> triggers = new ArrayList<>();
        for (String line : section.getStringList("Skills")) {
            MobDefinition.SkillTrigger trigger = MobDefinition.SkillTrigger.parse(line);
            if (trigger == null) {
                ExtraTriggers.warnUnparsed(line, () -> LOGGER.warn("Item '{}' skill line invalid: {}", id, line));
            } else {
                triggers.add(trigger);
            }
        }

        int model = section.getInt("Model", -1);
        String display = section.getString("Display", id);
        List<String> lore = List.copyOf(section.getStringList("Lore"));

        return new FabricItemDefinition(id, item, model, display, lore, List.copyOf(triggers));
    }
}
