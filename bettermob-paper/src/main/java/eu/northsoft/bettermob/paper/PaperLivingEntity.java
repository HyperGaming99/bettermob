package eu.northsoft.bettermob.paper;

import eu.northsoft.bettermob.platform.PlatformEntity;
import eu.northsoft.bettermob.platform.PlatformLivingEntity;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;

public class PaperLivingEntity extends PaperEntity implements PlatformLivingEntity {
    public PaperLivingEntity(LivingEntity entity) {
        super(entity);
    }

    private LivingEntity living() {
        return (LivingEntity) entity;
    }

    @Override
    public double health() {
        return living().getHealth();
    }

    @Override
    public void health(double health) {
        living().setHealth(Math.max(0, Math.min(health, maxHealth())));
    }

    @Override
    public double maxHealth() {
        AttributeInstance attribute = living().getAttribute(Attribute.MAX_HEALTH);
        return attribute == null ? living().getHealth() : attribute.getValue();
    }

    @Override
    public void maxHealth(double maxHealth) {
        AttributeInstance attribute = living().getAttribute(Attribute.MAX_HEALTH);
        if (attribute != null) attribute.setBaseValue(maxHealth);
    }

    @Override
    public void damage(double amount, PlatformEntity source) {
        if (source == null) living().damage(amount);
        else living().damage(amount, PaperAdapters.bukkit(source));
    }

    @Override
    public void addPotionEffect(String type, int durationTicks, int amplifier) {
        if (type == null) return;
        org.bukkit.potion.PotionEffectType pet = org.bukkit.potion.PotionEffectType.getByName(type.toUpperCase(java.util.Locale.ROOT));
        if (pet == null) {
            pet = org.bukkit.Registry.POTION_EFFECT_TYPE.get(org.bukkit.NamespacedKey.fromString(type.toLowerCase(java.util.Locale.ROOT)));
        }
        if (pet != null) {
            living().addPotionEffect(new org.bukkit.potion.PotionEffect(pet, durationTicks, amplifier));
        }
    }

    @Override
    public void clearPotionEffects() {
        for (org.bukkit.potion.PotionEffect effect : living().getActivePotionEffects()) {
            living().removePotionEffect(effect.getType());
        }
    }

    @Override
    public void removePotionEffect(String type) {
        if (type == null) return;
        String normalized = type.trim();
        org.bukkit.potion.PotionEffectType potionType = org.bukkit.potion.PotionEffectType.getByName(normalized.toUpperCase(java.util.Locale.ROOT));
        if (potionType == null) {
            org.bukkit.NamespacedKey key = org.bukkit.NamespacedKey.fromString(normalized.toLowerCase(java.util.Locale.ROOT));
            if (key != null) potionType = org.bukkit.Registry.POTION_EFFECT_TYPE.get(key);
        }
        if (potionType != null) living().removePotionEffect(potionType);
    }

    @Override
    public LivingEntity handle() {
        return living();
    }
}
