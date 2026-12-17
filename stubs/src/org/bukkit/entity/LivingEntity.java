package org.bukkit.entity;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
public interface LivingEntity extends Entity {
  boolean addPotionEffect(PotionEffect effect);
  boolean hasPotionEffect(PotionEffectType type);
  void removePotionEffect(PotionEffectType type);
}
