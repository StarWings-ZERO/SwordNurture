package com.starwings.swordnurture.combat;

import com.starwings.swordnurture.SwordNurture;
import com.starwings.swordnurture.component.SwordNurtureData;
import com.starwings.swordnurture.component.SwordRealm;
import com.starwings.swordnurture.registry.ModComponents;
import com.starwings.swordnurture.registry.ModItems;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

public class SwordCombatHelper {
    private static final Identifier REALM_DAMAGE_ID = Identifier.of(SwordNurture.MOD_ID, "realm_attack_damage");
    private static final Identifier REALM_SPEED_ID = Identifier.of(SwordNurture.MOD_ID, "realm_attack_speed");
    private static final Identifier TEMPER_DAMAGE_ID = Identifier.of(SwordNurture.MOD_ID, "temperament_attack_damage");
    private static final Identifier TEMPER_SPEED_ID = Identifier.of(SwordNurture.MOD_ID, "temperament_attack_speed");
    private static final Identifier TEMPER_MOVE_ID = Identifier.of(SwordNurture.MOD_ID, "temperament_movement_speed");
    private static final Identifier SWIFT_FOLLOW_SPEED_ID = Identifier.of(SwordNurture.MOD_ID, "swift_follow_attack_speed");

    public static void register() {
        // 切换主手装备时即时刷新玩家灵威属性
        ServerEntityEvents.EQUIPMENT_CHANGE.register((entity, slot, previousStack, currentStack) -> {
            if (entity instanceof ServerPlayerEntity player && slot == EquipmentSlot.MAINHAND) {
                updatePlayerAttributes(player, currentStack);
            }
        });

        // 玩家登录进服时立即刷新一次
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                updatePlayerAttributes(handler.player, handler.player.getMainHandStack()));

        // 受击后处理：重锋额外击退（不改写物品数据，不会触发举剑重置）
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
            if (blocked || damageTaken <= 2.0f) return;
            if (!(source.getAttacker() instanceof ServerPlayerEntity player)) return;

            SwordNurtureData data = getActiveOwnedData(player, player.getMainHandStack());
            if (data == null || data.spiritEnergy() <= 0) return;

            if ("重锋".equals(data.temperament())) {
                double strength = 0.30 + data.realm() * 0.08;
                entity.takeKnockback(
                        strength,
                        MathHelper.sin(player.getYaw() * MathHelper.RADIANS_PER_DEGREE),
                        -MathHelper.cos(player.getYaw() * MathHelper.RADIANS_PER_DEGREE)
                );
            }
        });

        // 击杀生物后处理：末影龙必掉龙骨 / 嗜血回灵回血 / 通玄微弱回灵
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (entity instanceof net.minecraft.entity.boss.dragon.EnderDragonEntity dragon && dragon.getWorld() instanceof ServerWorld sw) {
                int count = 2 + sw.getRandom().nextInt(3); // 2~4 根龙骨
                dragon.dropStack(new ItemStack(ModItems.DRAGON_BONE, count));
            }
            if (!(entity instanceof MobEntity)) return;
            if (!(damageSource.getAttacker() instanceof ServerPlayerEntity player)) return;

            ItemStack mainHand = player.getMainHandStack();
            SwordNurtureData data = getActiveOwnedData(player, mainHand);
            if (data == null) return;

            if ("嗜血".equals(data.temperament())) {
                SwordNurtureData updated = data.withAddedSpiritEnergy(20);
                if (updated != data) {
                    mainHand.set(ModComponents.SWORD_DATA, updated);
                    updatePlayerAttributes(player, mainHand);
                }
                player.heal(2.0f); // 回复 1 颗心
                if (player.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(
                            DustParticleEffect.DEFAULT,
                            entity.getX(), entity.getBodyY(0.5), entity.getZ(),
                            10, 0.3, 0.3, 0.3, 0.02
                    );
                }
            } else if ("通玄".equals(data.temperament())) {
                SwordNurtureData updated = data.withAddedSpiritEnergy(6);
                if (updated != data) {
                    mainHand.set(ModComponents.SWORD_DATA, updated);
                    updatePlayerAttributes(player, mainHand);
                }
                if (player.getWorld() instanceof ServerWorld serverWorld) {
                    serverWorld.spawnParticles(
                            ParticleTypes.SOUL_FIRE_FLAME,
                            entity.getX(), entity.getBodyY(0.5), entity.getZ(),
                            6, 0.25, 0.25, 0.25, 0.02
                    );
                }
            }
        });
    }

    public static SwordNurtureData getActiveOwnedData(ServerPlayerEntity player, ItemStack stack) {
        if (stack.isEmpty()) return null;
        SwordNurtureData data = stack.get(ModComponents.SWORD_DATA);
        if (data == null || !data.isAwakened() || !data.isOwnedBy(player)) {
            return null;
        }
        return data;
    }

    /**
     * 计算当前实际发挥的境界伤害加成（包含境界内修为微幅成长；灵力为 0 时减半）
     */
    public static double getEffectiveRealmDamage(SwordNurtureData data) {
        if (!data.isAwakened()) return 0.0;
        SwordRealm realm = SwordRealm.byLevel(data.realm());
        double progressBonus = 0.0;
        if (realm.getMaxCultivation() < Integer.MAX_VALUE && realm.getMaxCultivation() > 0) {
            progressBonus = Math.min(1.0, (double) data.cultivation() / realm.getMaxCultivation());
        }
        double total = realm.getAttackDamageBonus() + progressBonus;
        return data.spiritEnergy() > 0 ? total : total * 0.5;
    }

    /**
     * 计算重锋额外面板伤害
     */
    public static double getHeavyEdgeDamage(SwordNurtureData data) {
        if (!data.isAwakened() || !"重锋".equals(data.temperament())) return 0.0;
        double bonus = 1.5 + data.realm() * 1.1; // 蕴芒 +2.6 -> 太虚 +5.9
        return data.spiritEnergy() > 0 ? bonus : bonus * 0.5;
    }

    public static void updatePlayerAttributes(ServerPlayerEntity player, ItemStack mainHand) {
        SwordNurtureData data = getActiveOwnedData(player, mainHand);
        if (data == null) {
            clearModifiers(player);
            return;
        }

        SwordRealm realm = SwordRealm.byLevel(data.realm());
        boolean hasEnergy = data.spiritEnergy() > 0;

        double realmDamage = getEffectiveRealmDamage(data);
        double realmSpeed = hasEnergy ? realm.getAttackSpeedBonus() : realm.getAttackSpeedBonus() * 0.5;

        setModifier(player, EntityAttributes.GENERIC_ATTACK_DAMAGE, REALM_DAMAGE_ID, realmDamage, EntityAttributeModifier.Operation.ADD_VALUE);
        setModifier(player, EntityAttributes.GENERIC_ATTACK_SPEED, REALM_SPEED_ID, realmSpeed, EntityAttributeModifier.Operation.ADD_VALUE);

        // 先天剑格属性差异
        String temper = data.temperament();
        double temperDamage = getHeavyEdgeDamage(data);
        double temperSpeedMult = 0.0;
        double temperMoveMult = 0.0;

        if (hasEnergy) {
            if ("灵动".equals(temper)) {
                temperSpeedMult = 0.15; // +15% 攻速
                temperMoveMult = 0.08;  // +8% 移速
            } else if ("重锋".equals(temper)) {
                temperSpeedMult = -0.08; // -8% 攻速
            }
        }

        setModifier(player, EntityAttributes.GENERIC_ATTACK_DAMAGE, TEMPER_DAMAGE_ID, temperDamage, EntityAttributeModifier.Operation.ADD_VALUE);
        setModifier(player, EntityAttributes.GENERIC_ATTACK_SPEED, TEMPER_SPEED_ID, temperSpeedMult, EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        setModifier(player, EntityAttributes.GENERIC_MOVEMENT_SPEED, TEMPER_MOVE_ID, temperMoveMult, EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

        double swiftBonus = (hasEnergy && data.arts().contains(com.starwings.swordnurture.component.SwordArt.SWIFT_FOLLOW.getId())) ? 0.18 : 0.0;
        setModifier(player, EntityAttributes.GENERIC_ATTACK_SPEED, SWIFT_FOLLOW_SPEED_ID, swiftBonus, EntityAttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }

    /**
     * 供 Mixin 在玩家命中瞬间结算条件增伤（孤傲强敌增伤 / 重锋破甲）
     */
    public static float modifyConditionalDamage(ServerPlayerEntity player, Entity target, float damage) {
        if (!(target instanceof LivingEntity living)) {
            return damage;
        }
        float modified = damage;
        SwordNurtureData data = getActiveOwnedData(player, player.getMainHandStack());
        if (data != null && data.spiritEnergy() > 0) {
            String temper = data.temperament();
            if ("孤傲".equals(temper)) {
                boolean highHp = living.getHealth() >= living.getMaxHealth() * 0.75f;
                boolean bossOrElite = living.getMaxHealth() >= 50.0f;
                if (highHp || bossOrElite) {
                    modified *= 1.25f;
                }
            } else if ("重锋".equals(temper)) {
                int armor = living.getArmor();
                if (armor > 0) {
                    modified += Math.min(4.0f, armor * 0.15f);
                }
            }
        }

        modified = AgilityArtsManager.modifyOutgoingDamage(player, living, modified);
        modified = BloodArtsManager.modifyOutgoingDamage(player, living, modified);
        return FiveElementsManager.modifyOutgoingDamage(player, living, modified);
    }

    public static String getTemperamentSummary(String temperament) {
        return switch (temperament) {
            case "灵动" -> "轻身快剑（攻速 +15%、移速 +8%）";
            case "嗜血" -> "饮血生灵（杀敌回灵 +20、回血 1 颗心）";
            case "重锋" -> "重剑破甲（高额外伤、破甲强击退、攻速 -8%）";
            case "通玄" -> "道法自然（聚灵 +25%、杀敌回灵 +6）";
            case "孤傲" -> "唯我独尊（对高血量/强敌伤害 +25%）";
            default -> "无";
        };
    }

    private static void clearModifiers(ServerPlayerEntity player) {
        removeModifier(player, EntityAttributes.GENERIC_ATTACK_DAMAGE, REALM_DAMAGE_ID);
        removeModifier(player, EntityAttributes.GENERIC_ATTACK_SPEED, REALM_SPEED_ID);
        removeModifier(player, EntityAttributes.GENERIC_ATTACK_DAMAGE, TEMPER_DAMAGE_ID);
        removeModifier(player, EntityAttributes.GENERIC_ATTACK_SPEED, TEMPER_SPEED_ID);
        removeModifier(player, EntityAttributes.GENERIC_MOVEMENT_SPEED, TEMPER_MOVE_ID);
        removeModifier(player, EntityAttributes.GENERIC_ATTACK_SPEED, SWIFT_FOLLOW_SPEED_ID);
    }

    private static void setModifier(ServerPlayerEntity player, RegistryEntry<EntityAttribute> attribute,
                                    Identifier id, double value, EntityAttributeModifier.Operation operation) {
        EntityAttributeInstance instance = player.getAttributeInstance(attribute);
        if (instance == null) return;
        instance.removeModifier(id);
        if (Math.abs(value) > 1e-5) {
            instance.addTemporaryModifier(new EntityAttributeModifier(id, value, operation));
        }
    }

    private static void removeModifier(ServerPlayerEntity player, RegistryEntry<EntityAttribute> attribute, Identifier id) {
        EntityAttributeInstance instance = player.getAttributeInstance(attribute);
        if (instance != null) {
            instance.removeModifier(id);
        }
    }
}