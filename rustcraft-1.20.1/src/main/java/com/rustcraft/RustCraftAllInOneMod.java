package com.rustcraft;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.LootableContainerBlockEntity;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.ai.goal.ActiveTargetGoal;
import net.minecraft.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.ai.goal.WanderAroundFarGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.loot.LootTables;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.RaycastContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.EulerAngle;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.noise.OctaveSimplexNoiseSampler;
import net.minecraft.util.math.random.ChunkRandom;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.GameRules;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.PersistentState;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.World;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.VerticalBlockSample;
import net.minecraft.world.gen.noise.NoiseConfig;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public class RustCraftAllInOneMod implements ModInitializer {
    public static final String MOD_ID = "rustcraft";
    private static final int TC_RADIUS = 16;
    private static final int MONUMENT_RADIUS = 28;
    private static final int SEA_LEVEL = 63;
    private static final int TARGET_BOT_PLAYERS = 10;
    private static final int CORPSE_MAX_AGE_TICKS = 12000;

    // --- БЛОКИ ---
    public static final Block TOOL_CUPBOARD = new ToolCupboardBlock(
            AbstractBlock.Settings.copy(Blocks.BARREL).strength(4.0f)
    );
    public static final Block MONUMENT_CORE = new Block(
            AbstractBlock.Settings.copy(Blocks.LODESTONE).strength(-1.0f, 3600000.0f)
    );
    public static final Block WORKBENCH_T1 = new WorkbenchBlock(1, AbstractBlock.Settings.copy(Blocks.CRAFTING_TABLE).strength(3.5f));
    public static final Block WORKBENCH_T2 = new WorkbenchBlock(2, AbstractBlock.Settings.copy(Blocks.SMITHING_TABLE).strength(5.0f));
    public static final Block WORKBENCH_T3 = new WorkbenchBlock(3, AbstractBlock.Settings.copy(Blocks.ANVIL).strength(7.0f));

    // Электричество: генератор/узел + авто-турель
    public static final Block POWER_NODE = new PowerNodeBlock(AbstractBlock.Settings.copy(Blocks.REDSTONE_BLOCK).strength(4.0f));
    public static final Block AUTO_TURRET = new AutoTurretBlock(AbstractBlock.Settings.copy(Blocks.DISPENSER).strength(6.0f));

    // --- ПРЕДМЕТЫ ---
    public static final Item BUILDING_HAMMER = new BuildingHammerItem(new Item.Settings().maxCount(1));
    public static final Item C4_CHARGE = new C4Item(new Item.Settings().maxCount(16));
    public static final Item BLUEPRINT = new BlueprintItem(new Item.Settings().maxCount(16));
    public static final Item RUST_RIFLE = new RustRifleItem(new Item.Settings().maxCount(1));

    // --- СУЩНОСТИ ---
    public static final EntityType<RaiderNpcEntity> RAIDER_NPC = Registry.register(
            Registries.ENTITY_TYPE,
            new Identifier(MOD_ID, "raider_npc"),
            FabricEntityTypeBuilder.create(SpawnGroup.MONSTER, RaiderNpcEntity::new)
                    .dimensions(EntityDimensions.fixed(0.6f, 1.95f))
                    .build()
    );

    private static final Map<UUID, SimpleInventory> CORPSE_LOOT = new HashMap<>();

    private static TcState state;
    private static int tickCounter = 0;

    @Override
    public void onInitialize() {
        registerBlock("tool_cupboard", TOOL_CUPBOARD);
        registerBlock("monument_core", MONUMENT_CORE);
        registerBlock("workbench_t1", WORKBENCH_T1);
        registerBlock("workbench_t2", WORKBENCH_T2);
        registerBlock("workbench_t3", WORKBENCH_T3);
        registerBlock("power_node", POWER_NODE);
        registerBlock("auto_turret", AUTO_TURRET);

        Registry.register(Registries.ITEM, new Identifier(MOD_ID, "building_hammer"), BUILDING_HAMMER);
        Registry.register(Registries.ITEM, new Identifier(MOD_ID, "c4_charge"), C4_CHARGE);
        Registry.register(Registries.ITEM, new Identifier(MOD_ID, "blueprint"), BLUEPRINT);
        Registry.register(Registries.ITEM, new Identifier(MOD_ID, "rust_rifle"), RUST_RIFLE);

        Registry.register(Registries.CHUNK_GENERATOR, new Identifier(MOD_ID, "island"), IslandChunkGenerator.CODEC);
        FabricDefaultAttributeRegistry.register(RAIDER_NPC, RaiderNpcEntity.createAttributes());

        ServerLifecycleEvents.SERVER_STARTED.register(this::onServerStarted);

        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, blockState, blockEntity) -> {
            if (world.isClient) return true;
            return canModify(world, pos, player);
        });

        // Смерть игрока или бота -> спавн лутаемого трупа с реальным инвентарём
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (!(entity.getWorld() instanceof ServerWorld world)) return;
            if (entity instanceof PlayerEntity player) {
                spawnCorpseFromPlayer(world, player);
            } else if (entity instanceof RaiderNpcEntity npc) {
                spawnCorpseFromBot(world, npc);
            }
        });

        // Открытие лута трупа по ПКМ
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient || hand != Hand.MAIN_HAND) return ActionResult.PASS;
            if (entity instanceof ArmorStandEntity stand && CORPSE_LOOT.containsKey(stand.getUuid())) {
                SimpleInventory inv = CORPSE_LOOT.get(stand.getUuid());
                player.openHandledScreen(new SimpleNamedScreenHandlerFactory(
                        (syncId, playerInventory, p) -> GenericContainerScreenHandler.createGeneric9x3(syncId, playerInventory, inv),
                        Text.literal("§cТруп: " + stand.getName().getString())
                ));
                return ActionResult.SUCCESS;
            }
            return ActionResult.PASS;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("tc")
                        .then(CommandManager.literal("add")
                                .then(CommandManager.argument("player", EntityArgumentType.player())
                                        .executes(ctx -> {
                                            ServerPlayerEntity sender = ctx.getSource().getPlayerOrThrow();
                                            ServerPlayerEntity target = EntityArgumentType.getPlayer(ctx, "player");
                                            TcEntry tc = getNearestTc(sender.getServerWorld(), sender.getBlockPos(), 6);
                                            if (tc == null || !tc.owner.equals(sender.getUuid())) {
                                                sender.sendMessage(Text.literal("§cВстаньте рядом со своим шкафом."), false);
                                                return 0;
                                            }
                                            tc.members.add(target.getUuid());
                                            state.markDirty();
                                            sender.sendMessage(Text.literal("§aДобавлен в шкаф: " + target.getName().getString()), false);
                                            return 1;
                                        })))));

        ServerTickEvents.END_SERVER_TICK.register(this::onServerTick);
    }

    private static void registerBlock(String id, Block block) {
        Registry.register(Registries.BLOCK, new Identifier(MOD_ID, id), block);
        Registry.register(Registries.ITEM, new Identifier(MOD_ID, id), new BlockItem(block, new Item.Settings()));
    }

    private void onServerStarted(MinecraftServer server) {
        ServerWorld overworld = server.getOverworld();
        overworld.getGameRules().get(GameRules.KEEP_INVENTORY).set(true, server);
        state = overworld.getPersistentStateManager().getOrCreate(
                TcState::fromNbt,
                TcState::new,
                MOD_ID + "_state"
        );
    }

    private void onServerTick(MinecraftServer server) {
        if (state == null) return;
        tickCounter++;

        ServerWorld overworld = server.getOverworld();

        // 1. Радиация на РТшках
        if (tickCounter % 20 == 0) {
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                if (isInMonument(player.getServerWorld(), player.getBlockPos()) && !hasRadProtection(player)) {
                    player.damage(player.getDamageSources().magic(), 2.0f);
                    player.sendMessage(Text.literal("§c[РАД] Высокая радиация! Наденьте защиту."), true);
                }
            }
        }

        // 2. Электричество: авто-турели стреляют по врагам при наличии питания
        if (tickCounter % 15 == 0) {
            tickTurrets(overworld);
        }

        // 3. Поддержание ~10 автономных НПС-игроков + очистка старых трупов
        if (tickCounter % 200 == 0) {
            maintainBotPlayers(overworld);
            cleanupCorpses(overworld);
        }

        // 4. Респавн лута на РТшках каждые 10 минут
        if (tickCounter % 12000 == 0) {
            for (MonumentEntry m : state.monuments) {
                ServerWorld w = server.getWorld(m.dimension);
                if (w != null) refillMonumentChests(w, m.pos);
            }
        }
    }

    private static void spawnCorpseFromPlayer(ServerWorld world, PlayerEntity player) {
        SimpleInventory inv = new SimpleInventory(27);
        int slot = 0;
        for (int i = 0; i < player.getInventory().size() && slot < 27; i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (!stack.isEmpty()) {
                inv.setStack(slot++, stack.copy());
                player.getInventory().setStack(i, ItemStack.EMPTY);
            }
        }
        if (slot > 0) {
            createCorpseEntity(world, player.getPos(), player.getName().getString(), inv);
        }
    }

    private static void spawnCorpseFromBot(ServerWorld world, RaiderNpcEntity bot) {
        SimpleInventory inv = new SimpleInventory(27);
        int slot = 0;
        if (bot.wood > 0) inv.setStack(slot++, new ItemStack(Items.OAK_PLANKS, Math.min(64, bot.wood)));
        if (bot.stone > 0) inv.setStack(slot++, new ItemStack(Items.COBBLESTONE, Math.min(64, bot.stone)));
        if (bot.iron > 0) inv.setStack(slot++, new ItemStack(Items.IRON_INGOT, Math.min(64, bot.iron)));
        if (bot.c4 > 0) inv.setStack(slot++, new ItemStack(C4_CHARGE, Math.min(16, bot.c4)));
        if (bot.wbTier >= 3) inv.setStack(slot++, new ItemStack(RUST_RIFLE, 1));

        if (slot > 0) {
            String name = bot.getCustomName() != null ? bot.getCustomName().getString() : "Рейдер";
            createCorpseEntity(world, bot.getPos(), name, inv);
        }
    }

    private static void createCorpseEntity(ServerWorld world, Vec3d pos, String ownerName, SimpleInventory inv) {
        ArmorStandEntity corpse = new ArmorStandEntity(world, pos.x, pos.y, pos.z);
        corpse.setCustomName(Text.literal(ownerName));
        corpse.setCustomNameVisible(true);
        corpse.setNoGravity(true);
        corpse.setInvulnerable(true);
        corpse.setBodyRotation(new EulerAngle(85f, 0f, 0f));
        corpse.equipStack(EquipmentSlot.HEAD, new ItemStack(Items.PLAYER_HEAD));
        corpse.equipStack(EquipmentSlot.CHEST, new ItemStack(Items.LEATHER_CHESTPLATE));
        world.spawnEntity(corpse);

        CORPSE_LOOT.put(corpse.getUuid(), inv);

        inv.addListener(sender -> {
            if (sender.isEmpty()) {
                CORPSE_LOOT.remove(corpse.getUuid());
                corpse.discard();
            }
        });
    }

    private static void cleanupCorpses(ServerWorld world) {
        CORPSE_LOOT.keySet().removeIf(uuid -> {
            Entity e = world.getEntity(uuid);
            if (e == null || e.age > CORPSE_MAX_AGE_TICKS) {
                if (e != null) e.discard();
                return true;
            }
            return false;
        });
    }

    private static void tickTurrets(ServerWorld world) {
        if (state == null) return;
        for (BlockPos turretPos : state.turrets) {
            if (!world.isChunkLoaded(turretPos)) continue;
            if (!hasPowerNear(world, turretPos, 12)) continue;

            Box range = new Box(turretPos).expand(16);
            List<LivingEntity> targets = world.getEntitiesByClass(LivingEntity.class, range, e -> {
                if (!e.isAlive() || e.isSpectator()) return false;
                if (e instanceof RaiderNpcEntity npc) {
                    return !npc.isBotPlayer() && state.cupboards.stream().noneMatch(tc -> tc.owner.equals(npc.getUuid()));
                }
                if (e instanceof PlayerEntity p) {
                    TcEntry tc = getNearestTc(world, turretPos, TC_RADIUS);
                    return tc != null && !tc.owner.equals(p.getUuid()) && !tc.members.contains(p.getUuid());
                }
                return false;
            });

            if (!targets.isEmpty()) {
                LivingEntity target = targets.get(0);
                shootBullet(world, Vec3d.ofCenter(turretPos.up()), target.getEyePos(), null, 5.0f);
            }
        }
    }

    private static boolean hasPowerNear(World world, BlockPos pos, int radius) {
        if (world.isReceivingRedstonePower(pos)) return true;
        for (BlockPos p : state.powerNodes) {
            if (p.getSquaredDistance(pos) <= radius * radius && world.isReceivingRedstonePower(p)) {
                return true;
            }
        }
        return false;
    }

    private static void maintainBotPlayers(ServerWorld world) {
        List<RaiderNpcEntity> bots = world.getEntitiesByClass(
                RaiderNpcEntity.class,
                new Box(0, -64, 0, 0, 320, 0).expand(512),
                RaiderNpcEntity::isBotPlayer
        );

        int missing = TARGET_BOT_PLAYERS - bots.size();
        for (int i = 0; i < missing; i++) {
            double angle = world.random.nextDouble() * Math.PI * 2;
            int dist = 24 + world.random.nextInt(140);
            BlockPos spawn = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                    new BlockPos((int) (Math.cos(angle) * dist), 0, (int) (Math.sin(angle) * dist)));

            RaiderNpcEntity bot = RAIDER_NPC.create(world);
            if (bot != null) {
                bot.setBotPlayer(true);
                bot.setCustomName(Text.literal("Player_" + (100 + world.random.nextInt(899))));
                bot.refreshPositionAndAngles(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, 0, 0);
                world.spawnEntity(bot);
            }
        }
    }

    private static void shootBullet(ServerWorld world, Vec3d start, Vec3d end, LivingEntity shooter, float damage) {
        Vec3d hitPos = end;

        BlockHitResult bhr = world.raycast(new RaycastContext(
                start, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE,
                shooter != null ? shooter : new ArrowEntity(world, start.x, start.y, start.z)
        ));
        if (bhr.getType() != BlockHitResult.Type.MISS) {
            hitPos = bhr.getPos();
        }

        Box box = new Box(start, hitPos).expand(0.35);
        LivingEntity hitEntity = null;
        double best = start.distanceTo(hitPos);
        for (LivingEntity e : world.getEntitiesByClass(LivingEntity.class, box, e -> e != shooter && e.isAlive())) {
            EntityHitResult ehr = new EntityHitResult(e, e.getPos());
            double d = start.distanceTo(ehr.getPos());
            if (d < best) {
                best = d;
                hitEntity = e;
            }
        }

        if (hitEntity != null) {
            hitEntity.damage(
                    shooter instanceof PlayerEntity p
                            ? world.getDamageSources().playerAttack(p)
                            : world.getDamageSources().mobAttack(shooter != null ? shooter : hitEntity),
                    damage
            );
            hitPos = hitEntity.getEyePos();
        }

        int steps = Math.min(24, (int) (start.distanceTo(hitPos) * 2));
        for (int i = 1; i <= steps; i++) {
            double t = i / (double) Math.max(1, steps);
            world.spawnParticles(ParticleTypes.CRIT,
                    start.x + (hitPos.x - start.x) * t,
                    start.y + (hitPos.y - start.y) * t,
                    start.z + (hitPos.z - start.z) * t,
                    1, 0, 0, 0, 0);
        }
        world.playSound(null, BlockPos.ofFloored(start), SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.PLAYERS, 0.25f, 1.9f);
    }

    private static int getNearbyWorkbenchTier(World world, BlockPos pos, int radius) {
        int tier = 0;
        for (BlockPos p : BlockPos.iterate(pos.add(-radius, -3, -radius), pos.add(radius, 3, radius))) {
            Block b = world.getBlockState(p).getBlock();
            if (b == WORKBENCH_T3) return 3;
            if (b == WORKBENCH_T2) tier = Math.max(tier, 2);
            if (b == WORKBENCH_T1) tier = Math.max(tier, 1);
        }
        return tier;
    }

    private static void refillMonumentChests(ServerWorld world, BlockPos center) {
        for (int dx = -12; dx <= 12; dx += 4) {
            for (int dz = -12; dz <= 12; dz += 4) {
                BlockPos p = center.add(dx, 1, dz);
                BlockEntity be = world.getBlockEntity(p);
                if (be instanceof LootableContainerBlockEntity chest) {
                    chest.setLootTable(LootTables.SIMPLE_DUNGEON_CHEST, world.random.nextLong());
                    chest.markDirty();
                }
            }
        }
    }

    private static boolean hasRadProtection(PlayerEntity player) {
        ItemStack head = player.getEquippedStack(EquipmentSlot.HEAD);
        ItemStack chest = player.getEquippedStack(EquipmentSlot.CHEST);
        return head.isOf(Items.TURTLE_HELMET) || chest.isOf(Items.NETHERITE_CHESTPLATE);
    }

    private static boolean isInMonument(World world, BlockPos pos) {
        if (state == null) return false;
        RegistryKey<World> dim = world.getRegistryKey();
        for (MonumentEntry m : state.monuments) {
            if (m.dimension.equals(dim) && m.pos.getSquaredDistance(pos) <= MONUMENT_RADIUS * MONUMENT_RADIUS) {
                return true;
            }
        }
        return false;
    }

    public static boolean canModify(World world, BlockPos pos, PlayerEntity player) {
        if (state == null || player.isCreative()) return true;
        TcEntry tc = getNearestTc(world, pos, TC_RADIUS);
        if (tc == null) return true;
        return tc.owner.equals(player.getUuid()) || tc.members.contains(player.getUuid());
    }

    public static TcEntry getNearestTc(World world, BlockPos pos, int radius) {
        if (state == null) return null;
        RegistryKey<World> dim = world.getRegistryKey();
        TcEntry best = null;
        double bestDist = radius * radius;
        for (TcEntry entry : state.cupboards) {
            if (!entry.dimension.equals(dim)) continue;
            double d = entry.pos.getSquaredDistance(pos);
            if (d <= bestDist) {
                bestDist = d;
                best = entry;
            }
        }
        return best;
    }

    // --- ГЕНЕРАТОР ОСТРОВА + АВТО-РТШКИ ---
    public static class IslandChunkGenerator extends ChunkGenerator {
        public static final Codec<IslandChunkGenerator> CODEC = RecordCodecBuilder.create(instance ->
                instance.group(
                        BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
                        Codec.INT.optionalFieldOf("island_radius", 260).forGetter(g -> g.islandRadius)
                ).apply(instance, IslandChunkGenerator::new)
        );

        private final int islandRadius;

        public IslandChunkGenerator(BiomeSource biomeSource, int islandRadius) {
            super(biomeSource);
            this.islandRadius = islandRadius;
        }

        @Override protected Codec<? extends ChunkGenerator> getCodec() { return CODEC; }

        @Override
        public CompletableFuture<Chunk> populateNoise(Executor executor, Blender blender, NoiseConfig noiseConfig,
                                                      StructureAccessor structureAccessor, Chunk chunk) {
            return CompletableFuture.supplyAsync(() -> {
                ChunkPos cp = chunk.getPos();
                ChunkRandom rand = new ChunkRandom(ChunkRandom.RandomProvider.XOROSHIRO.create(cp.toLong()));
                OctaveSimplexNoiseSampler noise = new OctaveSimplexNoiseSampler(rand, List.of(0, 1, 2));
                BlockPos.Mutable pos = new BlockPos.Mutable();

                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        int wx = cp.getStartX() + lx;
                        int wz = cp.getStartZ() + lz;
                        double dist = Math.hypot(wx, wz);
                        double falloff = Math.max(0.0, 1.0 - (dist / islandRadius));
                        double n = noise.sample(wx * 0.015, wz * 0.015, false) * 14.0;
                        int height = (int) (SEA_LEVEL - 12 + falloff * 34 + n);

                        for (int y = chunk.getBottomY(); y <= Math.max(height, SEA_LEVEL); y++) {
                            pos.set(lx, y, lz);
                            if (y == chunk.getBottomY()) chunk.setBlockState(pos, Blocks.BEDROCK.getDefaultState(), false);
                            else if (y <= height) {
                                if (y < SEA_LEVEL - 2) chunk.setBlockState(pos, Blocks.STONE.getDefaultState(), false);
                                else if (y <= SEA_LEVEL + 1) chunk.setBlockState(pos, Blocks.SAND.getDefaultState(), false);
                                else if (y == height) chunk.setBlockState(pos, Blocks.GRASS_BLOCK.getDefaultState(), false);
                                else chunk.setBlockState(pos, Blocks.DIRT.getDefaultState(), false);
                            } else if (y <= SEA_LEVEL) {
                                chunk.setBlockState(pos, Blocks.WATER.getDefaultState(), false);
                            }
                        }
                    }
                }
                return chunk;
            }, executor);
        }

        @Override
        public void generateFeatures(StructureWorldAccess world, Chunk chunk, StructureAccessor structureAccessor) {
            ChunkPos cp = chunk.getPos();
            int[][] rts = {{80, 0}, {-80, 0}, {0, 80}, {0, -80}};
            for (int[] rt : rts) {
                if (cp.x == (rt[0] >> 4) && cp.z == (rt[1] >> 4) && world instanceof ServerWorld sw) {
                    BlockPos center = sw.getTopPosition(Heightmap.Type.WORLD_SURFACE, new BlockPos(rt[0], 0, rt[1]));
                    buildMonument(sw, center);
                }
            }
        }

        private void buildMonument(ServerWorld world, BlockPos center) {
            for (int dx = -12; dx <= 12; dx++) {
                for (int dz = -12; dz <= 12; dz++) {
                    BlockPos p = center.add(dx, 0, dz);
                    world.setBlockState(p, Blocks.STONE_BRICKS.getDefaultState(), 3);
                    if (Math.abs(dx) == 12 || Math.abs(dz) == 12) world.setBlockState(p.up(), Blocks.IRON_BARS.getDefaultState(), 3);
                }
            }
            world.setBlockState(center.up(), MONUMENT_CORE.getDefaultState(), 3);
            world.setBlockState(center.add(6, 1, 6), Blocks.CHEST.getDefaultState(), 3);
            world.setBlockState(center.add(-6, 1, -6), Blocks.CHEST.getDefaultState(), 3);
            refillMonumentChests(world, center);

            if (state != null && state.monuments.stream().noneMatch(m -> m.pos.equals(center))) {
                state.monuments.add(new MonumentEntry(world.getRegistryKey(), center));
                state.markDirty();
            }

            RaiderNpcEntity guard = RAIDER_NPC.create(world);
            if (guard != null) {
                guard.setBotPlayer(false);
                guard.refreshPositionAndAngles(center.getX() + 3, center.getY() + 1, center.getZ(), 0, 0);
                world.spawnEntity(guard);
            }
        }

        @Override public void buildSurface(ChunkRegion region, StructureAccessor structures, NoiseConfig noiseConfig, Chunk chunk) {}
        @Override public void populateEntities(ChunkRegion region) {}
        @Override public int getWorldHeight() { return 384; }
        @Override public int getSeaLevel() { return SEA_LEVEL; }
        @Override public int getMinimumY() { return -64; }
        @Override public int getHeight(int x, int z, Heightmap.Type heightmap, HeightLimitView world, NoiseConfig noiseConfig) { return SEA_LEVEL + 6; }
        @Override public VerticalBlockSample getColumnSample(int x, int z, HeightLimitView world, NoiseConfig noiseConfig) { return new VerticalBlockSample(0, new BlockState[0]); }
        @Override public void getDebugHudText(List<String> text, NoiseConfig noiseConfig, BlockPos pos) {}
        @Override public void carve(ChunkRegion chunkRegion, long seed, NoiseConfig noiseConfig, BiomeAccess biomeAccess, StructureAccessor structureAccessor, Chunk chunk, GenerationStep.Carver carverStep) {}
        @Override public void setStructureStarts(net.minecraft.registry.DynamicRegistryManager registryManager, StructureAccessor structureAccessor, Chunk chunk, net.minecraft.structure.StructureTemplateManager structureTemplateManager) {}
        @Override public void addStructureReferences(StructureWorldAccess world, StructureAccessor structureAccessor, Chunk chunk) {}
    }

    // --- БЛОКИ ---
    public static class WorkbenchBlock extends Block {
        private final int tier;
        public WorkbenchBlock(int tier, Settings settings) { super(settings); this.tier = tier; }
        @Override
        public ActionResult onUse(BlockState stateBlock, World world, BlockPos pos, PlayerEntity player, Hand hand, BlockHitResult hit) {
            if (!world.isClient) player.sendMessage(Text.literal("§6[Верстак T" + tier + "] §fДоступно изучение чертежей до T" + tier), true);
            return ActionResult.SUCCESS;
        }
    }

    public static class PowerNodeBlock extends Block {
        public PowerNodeBlock(Settings settings) { super(settings); }
        @Override
        public void onPlaced(World world, BlockPos pos, BlockState stateBlock, LivingEntity placer, ItemStack stack) {
            if (!world.isClient && state != null) { state.powerNodes.add(pos.toImmutable()); state.markDirty(); }
        }
        @Override
        public void onStateReplaced(BlockState stateBlock, World world, BlockPos pos, BlockState newState, boolean moved) {
            if (!world.isClient && !stateBlock.isOf(newState.getBlock()) && state != null) { state.powerNodes.remove(pos); state.markDirty(); }
            super.onStateReplaced(stateBlock, world, pos, newState, moved);
        }
    }

    public static class AutoTurretBlock extends Block {
        public AutoTurretBlock(Settings settings) { super(settings); }
        @Override
        public void onPlaced(World world, BlockPos pos, BlockState stateBlock, LivingEntity placer, ItemStack stack) {
            if (!world.isClient && state != null) { state.turrets.add(pos.toImmutable()); state.markDirty(); }
        }
        @Override
        public void onStateReplaced(BlockState stateBlock, World world, BlockPos pos, BlockState newState, boolean moved) {
            if (!world.isClient && !stateBlock.isOf(newState.getBlock()) && state != null) { state.turrets.remove(pos); state.markDirty(); }
            super.onStateReplaced(stateBlock, world, pos, newState, moved);
        }
    }

    public static class ToolCupboardBlock extends Block {
        public ToolCupboardBlock(Settings settings) { super(settings); }
        @Override
        public void onPlaced(World world, BlockPos pos, BlockState stateBlock, LivingEntity placer, ItemStack stack) {
            if (!world.isClient && placer instanceof PlayerEntity player && state != null) {
                state.cupboards.add(new TcEntry(world.getRegistryKey(), pos.toImmutable(), player.getUuid(), new HashSet<>()));
                state.markDirty();
                player.sendMessage(Text.literal("§6[TC] §fШкаф установлен. Радиус: " + TC_RADIUS), false);
            }
        }
        @Override
        public void onStateReplaced(BlockState stateBlock, World world, BlockPos pos, BlockState newState, boolean moved) {
            if (!world.isClient && !stateBlock.isOf(newState.getBlock()) && state != null) {
                state.cupboards.removeIf(e -> e.dimension.equals(world.getRegistryKey()) && e.pos.equals(pos));
                state.markDirty();
            }
            super.onStateReplaced(stateBlock, world, pos, newState, moved);
        }
    }

    // --- ПРЕДМЕТЫ ---
    public static class RustRifleItem extends Item {
        public RustRifleItem(Settings settings) { super(settings); }
        @Override
        public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
            ItemStack stack = user.getStackInHand(hand);
            if (!world.isClient) {
                if (!user.isCreative() && !consume(user, Items.IRON_NUGGET, 1)) {
                    user.sendMessage(Text.literal("§cНет патронов (нужны железные самородки)."), true);
                    return TypedActionResult.fail(stack);
                }
                Vec3d start = user.getEyePos();
                Vec3d end = start.add(user.getRotationVec(1.0f).multiply(65.0));
                shootBullet((ServerWorld) world, start, end, user, 8.0f);
                user.getItemCooldownManager().set(this, 6);
            }
            return TypedActionResult.success(stack, world.isClient);
        }
    }

    public static class BuildingHammerItem extends Item {
        public BuildingHammerItem(Settings settings) { super(settings); }
        @Override
        public ActionResult useOnBlock(ItemUsageContext ctx) {
            World world = ctx.getWorld();
            if (world.isClient) return ActionResult.SUCCESS;
            PlayerEntity player = ctx.getPlayer();
            if (player == null) return ActionResult.PASS;
            BlockPos pos = ctx.getBlockPos();
            if (!canModify(world, pos, player)) {
                player.sendMessage(Text.literal("§cНет доступа к шкафу!"), true);
                return ActionResult.FAIL;
            }
            Block current = world.getBlockState(pos).getBlock();
            if (current == Blocks.OAK_PLANKS) return upgrade(world, player, pos, Items.COBBLESTONE, 8, Blocks.COBBLESTONE, "Камень");
            if (current == Blocks.COBBLESTONE) return upgrade(world, player, pos, Items.IRON_INGOT, 6, Blocks.IRON_BLOCK, "Металл");
            if (current == Blocks.IRON_BLOCK) return upgrade(world, player, pos, Items.DIAMOND, 2, Blocks.OBSIDIAN, "МВК");
            return ActionResult.PASS;
        }
        private ActionResult upgrade(World world, PlayerEntity player, BlockPos pos, Item cost, int count, Block next, String label) {
            if (!consume(player, cost, count)) {
                player.sendMessage(Text.literal("§eНужно " + count + "x " + cost.getName().getString()), true);
                return ActionResult.FAIL;
            }
            world.setBlockState(pos, next.getDefaultState());
            world.playSound(null, pos, SoundEvents.BLOCK_ANVIL_USE, SoundCategory.BLOCKS, 0.7f, 1.3f);
            player.sendMessage(Text.literal("§aПрокачано до: " + label), true);
            return ActionResult.SUCCESS;
        }
    }

    public static class C4Item extends Item {
        public C4Item(Settings settings) { super(settings); }
        @Override
        public ActionResult useOnBlock(ItemUsageContext ctx) {
            World world = ctx.getWorld();
            if (world.isClient) return ActionResult.SUCCESS;
            PlayerEntity player = ctx.getPlayer();
            BlockPos pos = ctx.getBlockPos();
            Block block = world.getBlockState(pos).getBlock();
            ctx.getStack().decrement(1);
            world.playSound(null, pos, SoundEvents.ENTITY_TNT_PRIMED, SoundCategory.BLOCKS, 1.0f, 1.4f);
            float chance = block == Blocks.OAK_PLANKS ? 1.0f : block == Blocks.COBBLESTONE ? 0.75f : block == Blocks.IRON_BLOCK ? 0.45f : block == Blocks.OBSIDIAN ? 0.25f : 0.8f;
            if (world.random.nextFloat() <= chance) world.breakBlock(pos, false);
            world.createExplosion(player, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 1.8f, World.ExplosionSourceType.NONE);
            return ActionResult.SUCCESS;
        }
    }

    public static class BlueprintItem extends Item {
        public BlueprintItem(Settings settings) { super(settings); }
        @Override
        public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
            ItemStack stack = user.getStackInHand(hand);
            if (!world.isClient) {
                int wbTier = getNearbyWorkbenchTier(world, user.getBlockPos(), 5);
                if (wbTier < 2) {
                    user.sendMessage(Text.literal("§cНужен верстак минимум T2 рядом!"), true);
                    return TypedActionResult.fail(stack);
                }
                if (consume(user, Items.IRON_NUGGET, 16)) {
                    stack.decrement(1);
                    user.giveItemStack(wbTier >= 3 ? new ItemStack(RUST_RIFLE, 1) : new ItemStack(C4_CHARGE, 1));
                    user.sendMessage(Text.literal("§aЧертёж изучен на верстаке T" + wbTier + "!"), false);
                } else {
                    user.sendMessage(Text.literal("§eНужно 16x железных самородков."), true);
                }
            }
            return TypedActionResult.success(stack, world.isClient);
        }
    }

    // --- АВТОНОМНЫЙ НПС-ИГРОК (ДОБЫЧА -> ВЕРСТАК -> БАЗА -> РЕЙД) ---
    public static class RaiderNpcEntity extends HostileEntity {
        private boolean botPlayer = true;
        private int wood = 0, stone = 0, iron = 0, c4 = 0;
        private int wbTier = 0;
        private BlockPos homeTc = null;
        private int actionCooldown = 0;

        public RaiderNpcEntity(EntityType<? extends HostileEntity> entityType, World world) { super(entityType, world); }
        public boolean isBotPlayer() { return botPlayer; }
        public void setBotPlayer(boolean v) { this.botPlayer = v; }

        public static DefaultAttributeContainer.Builder createAttributes() {
            return HostileEntity.createHostileAttributes()
                    .add(EntityAttributes.GENERIC_MAX_HEALTH, 32.0)
                    .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.30)
                    .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 5.0)
                    .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 64.0);
        }

        @Override
        protected void initGoals() {
            this.goalSelector.add(1, new SwimGoal(this));
            this.goalSelector.add(2, new MeleeAttackGoal(this, 1.15, false));
            this.goalSelector.add(3, new WanderAroundFarGoal(this, 0.9));
            this.targetSelector.add(1, new ActiveTargetGoal<>(this, PlayerEntity.class, true));
        }

        @Override
        public void tick() {
            super.tick();
            if (this.getWorld().isClient) return;
            if (actionCooldown > 0) { actionCooldown--; return; }

            ServerWorld world = (ServerWorld) this.getWorld();

            LivingEntity target = this.getTarget();
            if (target != null && target.isAlive() && iron > 0 && this.squaredDistanceTo(target) < 45 * 45) {
                iron--;
                shootBullet(world, this.getEyePos(), target.getEyePos(), this, 4.5f);
                actionCooldown = 25;
                return;
            }

            if (wood < 24 || stone < 24 || iron < 12) {
                gatherResources(world);
                actionCooldown = 30;
                return;
            }

            if (homeTc == null && wood >= 16) {
                buildOwnBase(world);
                actionCooldown = 40;
                return;
            }

            if (homeTc != null && wbTier < 3 && stone >= 16 && iron >= 8) {
                upgradeWorkbench(world);
                actionCooldown = 40;
                return;
            }

            if (wbTier >= 2 && iron >= 8 && c4 < 2) {
                iron -= 8;
                c4++;
                actionCooldown = 40;
                return;
            }

            TcEntry enemyTc = findEnemyTc(world);
            if (enemyTc != null) {
                this.getNavigation().startMovingTo(enemyTc.pos.getX(), enemyTc.pos.getY(), enemyTc.pos.getZ(), 1.15);
                if (this.horizontalCollision) {
                    BlockPos wall = this.getBlockPos().offset(this.getHorizontalFacing()).up();
                    Block b = world.getBlockState(wall).getBlock();
                    if (b != Blocks.AIR && b != Blocks.BEDROCK) {
                        float chance = b == Blocks.OAK_PLANKS ? 1.0f : b == Blocks.COBBLESTONE ? 0.65f : b == Blocks.IRON_BLOCK ? 0.35f : 0.15f;
                        if (c4 > 0) c4--;
                        if (this.random.nextFloat() <= chance) world.breakBlock(wall, false);
                        world.createExplosion(this, wall.getX(), wall.getY(), wall.getZ(), 1.4f, World.ExplosionSourceType.NONE);
                    }
                    actionCooldown = 90;
                }
            }
        }

        private void gatherResources(ServerWorld world) {
            BlockPos center = this.getBlockPos();
            for (BlockPos p : BlockPos.iterate(center.add(-3, -1, -3), center.add(3, 3, 3))) {
                Block b = world.getBlockState(p).getBlock();
                if (b == Blocks.OAK_LOG || b == Blocks.OAK_PLANKS) {
                    world.breakBlock(p, false);
                    wood += 4;
                    return;
                }
                if (b == Blocks.STONE || b == Blocks.COBBLESTONE) {
                    world.breakBlock(p, false);
                    stone += 4;
                    return;
                }
                if (b == Blocks.IRON_ORE || b == Blocks.DEEPSLATE_IRON_ORE) {
                    world.breakBlock(p, false);
                    iron += 3;
                    return;
                }
            }
            this.getNavigation().startMovingTo(center.getX() + random.nextInt(16) - 8, center.getY(), center.getZ() + random.nextInt(16) - 8, 1.0);
        }

        private void buildOwnBase(ServerWorld world) {
            BlockPos base = this.getBlockPos();
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) == 2 || Math.abs(dz) == 2) {
                        world.setBlockState(base.add(dx, 0, dz), Blocks.OAK_PLANKS.getDefaultState(), 3);
                        world.setBlockState(base.add(dx, 1, dz), Blocks.OAK_PLANKS.getDefaultState(), 3);
                    }
                }
            }
            world.setBlockState(base, TOOL_CUPBOARD.getDefaultState(), 3);
            wood -= 16;
            homeTc = base;
            if (state != null) {
                state.cupboards.add(new TcEntry(world.getRegistryKey(), base, this.getUuid(), new HashSet<>()));
                state.markDirty();
            }
        }

        private void upgradeWorkbench(ServerWorld world) {
            wbTier++;
            stone -= 16;
            iron -= 8;
            Block wbBlock = wbTier == 1 ? WORKBENCH_T1 : wbTier == 2 ? WORKBENCH_T2 : WORKBENCH_T3;
            world.setBlockState(homeTc.east(), wbBlock.getDefaultState(), 3);
        }

        private TcEntry findEnemyTc(ServerWorld world) {
            if (state == null) return null;
            for (TcEntry tc : state.cupboards) {
                if (!tc.dimension.equals(world.getRegistryKey())) continue;
                if (tc.owner.equals(this.getUuid())) continue;
                if (tc.pos.getSquaredDistance(this.getBlockPos()) < 160 * 160) return tc;
            }
            return null;
        }
    }

    // --- СОХРАНЕНИЕ (PersistentState) ---
    public static class TcState extends PersistentState {
        public final List<TcEntry> cupboards = new ArrayList<>();
        public final List<MonumentEntry> monuments = new ArrayList<>();
        public final List<BlockPos> powerNodes = new ArrayList<>();
        public final List<BlockPos> turrets = new ArrayList<>();

        public static TcState fromNbt(NbtCompound nbt) {
            TcState s = new TcState();
            NbtList list = nbt.getList("cupboards", 10);
            for (int i = 0; i < list.size(); i++) {
                NbtCompound c = list.getCompound(i);
                RegistryKey<World> dim = RegistryKey.of(RegistryKeys.WORLD, new Identifier(c.getString("dim")));
                BlockPos pos = new BlockPos(c.getInt("x"), c.getInt("y"), c.getInt("z"));
                Set<UUID> members = new HashSet<>();
                NbtList ml = c.getList("members", 10);
                for (int j = 0; j < ml.size(); j++) members.add(ml.getCompound(j).getUuid("id"));
                s.cupboards.add(new TcEntry(dim, pos, c.getUuid("owner"), members));
            }
            NbtList mlist = nbt.getList("monuments", 10);
            for (int i = 0; i < mlist.size(); i++) {
                NbtCompound m = mlist.getCompound(i);
                RegistryKey<World> dim = RegistryKey.of(RegistryKeys.WORLD, new Identifier(m.getString("dim")));
                s.monuments.add(new MonumentEntry(dim, new BlockPos(m.getInt("x"), m.getInt("y"), m.getInt("z"))));
            }
            readPosList(nbt, "powerNodes", s.powerNodes);
            readPosList(nbt, "turrets", s.turrets);
            return s;
        }

        private static void readPosList(NbtCompound nbt, String key, List<BlockPos> out) {
            NbtList list = nbt.getList(key, 10);
            for (int i = 0; i < list.size(); i++) {
                NbtCompound p = list.getCompound(i);
                out.add(new BlockPos(p.getInt("x"), p.getInt("y"), p.getInt("z")));
            }
        }

        private static void writePosList(NbtCompound nbt, String key, List<BlockPos> in) {
            NbtList list = new NbtList();
            for (BlockPos p : in) {
                NbtCompound c = new NbtCompound();
                c.putInt("x", p.getX()); c.putInt("y", p.getY()); c.putInt("z", p.getZ());
                list.add(c);
            }
            nbt.put(key, list);
        }

        @Override
        public NbtCompound writeNbt(NbtCompound nbt) {
            NbtList list = new NbtList();
            for (TcEntry e : cupboards) {
                NbtCompound c = new NbtCompound();
                c.putString("dim", e.dimension.getValue().toString());
                c.putInt("x", e.pos.getX()); c.putInt("y", e.pos.getY()); c.putInt("z", e.pos.getZ());
                c.putUuid("owner", e.owner);
                NbtList ml = new NbtList();
                for (UUID id : e.members) { NbtCompound mc = new NbtCompound(); mc.putUuid("id", id); ml.add(mc); }
                c.put("members", ml);
                list.add(c);
            }
            nbt.put("cupboards", list);

            NbtList mlist = new NbtList();
            for (MonumentEntry m : monuments) {
                NbtCompound mc = new NbtCompound();
                mc.putString("dim", m.dimension.getValue().toString());
                mc.putInt("x", m.pos.getX()); mc.putInt("y", m.pos.getY()); mc.putInt("z", m.pos.getZ());
                mlist.add(mc);
            }
            nbt.put("monuments", mlist);
            writePosList(nbt, "powerNodes", powerNodes);
            writePosList(nbt, "turrets", turrets);
            return nbt;
        }
    }

    public record TcEntry(RegistryKey<World> dimension, BlockPos pos, UUID owner, Set<UUID> members) {}
    public record MonumentEntry(RegistryKey<World> dimension, BlockPos pos) {}

    private static boolean consume(PlayerEntity player, Item item, int amount) {
        if (player.isCreative()) return true;
        int total = 0;
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s.isOf(item)) total += s.getCount();
        }
        if (total < amount) return false;
        int left = amount;
        for (int i = 0; i < player.getInventory().size() && left > 0; i++) {
            ItemStack s = player.getInventory().getStack(i);
            if (s.isOf(item)) {
                int take = Math.min(left, s.getCount());
                s.decrement(take);
                left -= take;
            }
        }
        return true;
    }
}
