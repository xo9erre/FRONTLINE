package fr.fallenlegion;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Enregistrement des PNJ du lobby (fallenlegion:npc). */
public final class Npcs {
    private Npcs() {
    }

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, FallenLegion.MOD_ID);

    public static final RegistryObject<EntityType<NpcEntity>> NPC = ENTITIES.register("npc",
            () -> EntityType.Builder.<NpcEntity>of(NpcEntity::new, MobCategory.MISC).sized(0.6F, 1.8F).clientTrackingRange(10)
                    .build("fallenlegion:npc"));

    public static final RegistryObject<EntityType<BotEntity>> BOT = ENTITIES.register("bot",
            () -> EntityType.Builder.<BotEntity>of(BotEntity::new, MobCategory.MISC).sized(0.6F, 1.8F).clientTrackingRange(10)
                    .build("fallenlegion:bot"));

    public static void init(IEventBus modBus) {
        ENTITIES.register(modBus);
        modBus.addListener(Npcs::onAttributes);
    }

    private static void onAttributes(EntityAttributeCreationEvent e) {
        e.put(NPC.get(), NpcEntity.attributes().build());
        e.put(BOT.get(), BotEntity.attributes().build());
    }
}
