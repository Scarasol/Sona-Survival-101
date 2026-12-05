package com.scarasol.sona.rot;

import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class RotProductionGameTests {
    @GameTest(template = "rot_empty")
    public static void furnaceCooksIntoEmptyAndExistingStacks(GameTestHelper test) {
        furnacePair(test, Blocks.FURNACE, Items.BEEF, Items.COOKED_BEEF, 200, true);
    }

    @GameTest(template = "rot_empty")
    public static void smokerCooksIntoEmptyAndExistingStacks(GameTestHelper test) {
        furnacePair(test, Blocks.SMOKER, Items.BEEF, Items.COOKED_BEEF, 100, true);
    }

    @GameTest(template = "rot_empty")
    public static void blastFurnaceKeepsNonFoodRecipeCounts(GameTestHelper test) {
        furnacePair(test, Blocks.BLAST_FURNACE, Items.RAW_IRON, Items.IRON_INGOT, 100, false);
    }

    private static void furnacePair(GameTestHelper test, Block block, Item raw, Item cooked, int duration, boolean food) {
        test.runAfterDelay(8, () -> {
            long completion = test.getLevel().getGameTime() + 1;
            var empty = furnace(test, new BlockPos(1, 1, 1), block, raw, cooked, duration, completion, food, false);
            var occupied = furnace(test, new BlockPos(2, 1, 1), block, raw, cooked, duration, completion, food, true);
            test.runAfterDelay(1, () -> {
                test.assertTrue(empty.getItem(0).getCount() == 1 && occupied.getItem(0).getCount() == 1,
                        "The actual world tick must consume one ingredient per furnace");
                check(test, empty.getItem(2), cooked, 1, 0);
                check(test, occupied.getItem(2), cooked, 11, food ? 800.0 / 11 : 0);
                if (food) {
                    test.assertTrue(RotManager.getRotSaveTime(empty.getItem(2)) == completion
                                    && RotManager.getRotSaveTime(occupied.getItem(2)) == completion,
                            "Food products must be accounted at the completion tick");
                }
                test.succeed();
            });
        });
    }

    private static AbstractFurnaceBlockEntity furnace(GameTestHelper test, BlockPos pos, Block block,
                                                       Item input, Item output, int duration, long time,
                                                       boolean food, boolean occupied) {
        test.setBlock(pos, block);
        var furnace = (AbstractFurnaceBlockEntity) test.getBlockEntity(pos);
        furnace.setItem(0, food ? food(input, 2, 20, time, false) : new ItemStack(input, 2));
        if (occupied) {
            furnace.setItem(2, food ? food(output, 10, 80, time, false) : new ItemStack(output, 10));
        }
        var tag = furnace.saveWithoutMetadata();
        tag.putShort("BurnTime", (short) 2);
        tag.putShort("CookTime", (short) (duration - 1));
        tag.putShort("CookTimeTotal", (short) duration);
        furnace.load(tag);
        return furnace;
    }

    @GameTestGenerator
    public static Collection<TestFunction> vacuumTests() {
        if (!ModList.get().isLoaded("zombiekit")) return List.of();
        return List.of(vacuumTest("vacuumemptyoutputs", test -> liveVacuumPair(test, false)),
                vacuumTest("vacuumoccupiedoutputs", test -> liveVacuumPair(test, true)),
                vacuumTest("vacuumusespreviouslysettledinput", RotProductionGameTests::vacuumUsesSettledInput),
                vacuumTest("vacuumconsumptionisnotamovementsource", RotProductionGameTests::vacuumAndLaterMove));
    }

    private static TestFunction vacuumTest(String name, Consumer<GameTestHelper> action) {
        return new TestFunction("defaultBatch", "rotproductiongametests." + name, "sona:rot_empty",
                100, 0, true, action);
    }

    private static void liveVacuumPair(GameTestHelper test, boolean occupied) {
        test.runAfterDelay(8, () -> {
            long completion = test.getLevel().getGameTime() + 1;
            long inputTime = occupied ? completion : completion - 4;
            var normal = vacuum(test, new BlockPos(1, 1, 1), 2, 80, inputTime, false, occupied, completion);
            var wrapped = vacuum(test, new BlockPos(2, 1, 1), 2, 80, inputTime, true, occupied, completion);
            double normalRate = RotManager.observedRate(normal.storage.getItem(0), normal.block, null, test.getLevel());
            double wrappedRate = RotManager.observedRate(wrapped.storage.getItem(0), wrapped.block, null, test.getLevel());
            test.assertTrue(normalRate > wrappedRate, "The fixture must distinguish pre- and post-packaging age");
            test.runAfterDelay(1, () -> {
                checkVacuum(test, normal, 1, occupied ? 2 : 1, occupied ? 50 : 80 + 4 * normalRate, completion);
                checkVacuum(test, wrapped, 1, occupied ? 2 : 1, occupied ? 50 : 80 + 4 * wrappedRate, completion);
                test.succeed();
            });
        });
    }

    private static void vacuumUsesSettledInput(GameTestHelper test) {
        test.runAfterDelay(8, () -> {
            long now = test.getLevel().getGameTime();
            for (boolean occupied : new boolean[]{false, true}) {
                var vacuum = vacuum(test, new BlockPos(occupied ? 2 : 1, 1, 1), 1, 20, now, occupied,
                        occupied, now);
                var other = new SimpleContainer(food(Items.APPLE, 1, 80, now, occupied));
                RotTransactions.runBlockAutomation(test.getLevel(), vacuum.block, () ->
                        RotTransactions.runAutomation(test.getLevel(), other, () -> {
                            other.getItem(0).shrink(1);
                            vacuum.storage.getItem(0).grow(1);
                            check(test, vacuum.storage.getItem(0), Items.APPLE, 2, 20);
                            boundTick(test, vacuum.block);
                        }));
                checkVacuum(test, vacuum, 1, occupied ? 2 : 1, occupied ? 35 : 50, now);
                check(test, vacuum.storage.getItem(0), Items.APPLE, 1, 50);
            }
            test.succeed();
        });
    }

    private static void vacuumAndLaterMove(GameTestHelper test) {
        test.runAfterDelay(8, () -> {
            long now = test.getLevel().getGameTime();
            var vacuum = vacuum(test, new BlockPos(1, 1, 1), 1, 80, now, false, true, now);
            var other = new SimpleContainer(food(Items.APPLE, 1, 20, now, false), ItemStack.EMPTY);
            RotTransactions.runBlockAutomation(test.getLevel(), vacuum.block, () ->
                    RotTransactions.runAutomation(test.getLevel(), other, () -> {
                        boundTick(test, vacuum.block);
                        other.setItem(1, other.getItem(0).split(1));
                    }));
            checkVacuum(test, vacuum, 0, 2, 50, now);
            check(test, other.getItem(1), Items.APPLE, 1, 20);
            test.assertTrue(other.getItem(0).isEmpty(), "Independent transfer must conserve its own count");
            test.succeed();
        });
    }

    private static Machine vacuum(GameTestHelper test, BlockPos pos, int inputCount, double rot, long inputTime,
                                   boolean inputWrapped, boolean occupied, long outputTime) {
        Block block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("zombiekit", "vacuum_packaging_machine"));
        Item bag = ForgeRegistries.ITEMS.getValue(new ResourceLocation("zombiekit", "plastic_bag"));
        Item battery = ForgeRegistries.ITEMS.getValue(new ResourceLocation("zombiekit", "battery"));
        test.assertTrue(block != null && block != Blocks.AIR && bag != null && battery != null
                && bag != Items.AIR && battery != Items.AIR, "ZombieKit machine and supplies must be registered");
        test.setBlock(pos, block);
        BlockEntity entity = test.getBlockEntity(pos);
        test.assertTrue(entity instanceof Container, "Actual ZombieKit machine must expose its inventory");
        Container storage = (Container) entity;
        storage.setItem(0, food(Items.APPLE, inputCount, rot, inputTime, inputWrapped));
        if (occupied) storage.setItem(1, food(Items.APPLE, 1, 20, outputTime, true));
        storage.setItem(2, new ItemStack(bag, 2));
        storage.setItem(3, new ItemStack(battery));
        var tag = entity.saveWithoutMetadata();
        tag.putInt("VacuumPackagingTime", 199);
        tag.putInt("BatteryDuration", 0);
        entity.load(tag);
        return new Machine(entity, storage);
    }

    private static ItemStack food(Item item, int count, double rot, long time, boolean wrapped) {
        ItemStack stack = new ItemStack(item, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, time);
        if (wrapped) RotManager.putWarp(stack, true);
        return stack;
    }

    private static void checkVacuum(GameTestHelper test, Machine machine, int input, int output, double rot, long time) {
        ItemStack result = machine.storage.getItem(1);
        check(test, result, Items.APPLE, output, rot);
        test.assertTrue(RotManager.isWarped(result) && RotManager.getRotSaveTime(result) == time,
                "Packaged result must keep its wrapping state and completion tick");
        test.assertTrue(machine.storage.getItem(0).getCount() == input && machine.storage.getItem(2).getCount() == 1,
                "The actual packaging machine must consume one ingredient and one bag");
    }

    private static void check(GameTestHelper test, ItemStack stack, Item item, int count, double rot) {
        test.assertTrue(stack.is(item) && stack.getCount() == count && Math.abs(RotManager.getRot(stack) - rot) < 1.0E-7,
                "Expected " + count + " " + item + " at " + rot + ", got " + stack + " at " + RotManager.getRot(stack));
    }

    @SuppressWarnings("unchecked")
    private static void boundTick(GameTestHelper test, BlockEntity block) {
        try {
            BlockEntityTicker<BlockEntity> callback = (BlockEntityTicker<BlockEntity>) block.getBlockState()
                    .getTicker(test.getLevel(), block.getType());
            test.assertTrue(callback != null, "Installed block must supply a real server ticker");
            Class<?> type = Class.forName("net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity");
            var constructor = type.getDeclaredConstructor(LevelChunk.class, BlockEntity.class, BlockEntityTicker.class);
            constructor.setAccessible(true);
            TickingBlockEntity ticker = (TickingBlockEntity) constructor.newInstance(
                    test.getLevel().getChunkAt(block.getBlockPos()), block, callback);
            ticker.tick();
        } catch (ReflectiveOperationException failure) {
            test.fail("Unable to invoke the real bound block ticker: " + failure);
        }
    }

    private record Machine(BlockEntity block, Container storage) {
    }
}
