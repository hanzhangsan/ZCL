package com.zcl.gamebridge;

import com.zcl.input.InputCoordinates.Point;
import com.zcl.input.StackSplit;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

/** Converts a touch split to ordered, normal container PICKUP actions. No direct stack mutation. */
final class InventoryTouchSplit {
    private static final int MAX_SAFE_STACK = 99;
    private static final String VANILLA_INVENTORY_PACKAGE = "net.minecraft.client.gui.screens.inventory.";

    private final Field left, top, slots, slotX, slotY, slotIndex, slotContainer, playerField;
    private final Method getMenu, carried, item, count, copy, sameType, mayPlace, mayPickup, active, inventory, click, containerIndex;
    private final Object pickup;
    private final Class<?> slotType;
    private final Class<?> containerScreen;
    private final int playerStorageSlots;

    private InventoryTouchSplit(Object screen, Object game) throws ReflectiveOperationException {
        ClassLoader loader = screen.getClass().getClassLoader();
        containerScreen = Class.forName("net.minecraft.client.gui.screens.inventory.AbstractContainerScreen", false, loader);
        Class<?> container = containerScreen;
        Class<?> inventoryType = Class.forName("net.minecraft.world.entity.player.Inventory", false, loader);
        playerStorageSlots = inventoryType.getField("INVENTORY_SIZE").getInt(null);
        Class<?> menu = Class.forName("net.minecraft.world.inventory.AbstractContainerMenu", false, loader);
        Class<?> stack = Class.forName("net.minecraft.world.item.ItemStack", false, loader);
        Class<?> player = Class.forName("net.minecraft.world.entity.player.Player", false, loader);
        slotType = Class.forName("net.minecraft.world.inventory.Slot", false, loader);
        left = field(container, "leftPos");
        top = field(container, "topPos");
        slots = field(menu, "slots");
        slotX = field(slotType, "x");
        slotY = field(slotType, "y");
        slotIndex = field(slotType, "index");
        slotContainer = field(slotType, "container");
        playerField = field(game.getClass(), "player");
        inventory = player.getMethod("getInventory");
        getMenu = container.getMethod("getMenu");
        carried = menu.getMethod("getCarried");
        item = slotType.getMethod("getItem");
        count = stack.getMethod("getCount");
        copy = stack.getMethod("copy");
        sameType = stack.getMethod("isSameItemSameComponents", stack, stack);
        mayPlace = slotType.getMethod("mayPlace", stack);
        mayPickup = slotType.getMethod("mayPickup", player);
        active = slotType.getMethod("isActive");
        containerIndex = slotType.getMethod("getContainerSlot");
        Method selected = null;
        Object buttonAction = null;
        for (Method method : container.getDeclaredMethods()) {
            Class<?>[] p = method.getParameterTypes();
            if (!method.getName().equals("slotClicked") || p.length != 4 || p[0] != slotType
                    || p[1] != int.class || p[2] != int.class || !p[3].isEnum()
                    || Modifier.isStatic(method.getModifiers())) continue;
            for (Object candidate : p[3].getEnumConstants()) {
                if (((Enum<?>) candidate).name().equals("PICKUP")) {
                    selected = method;
                    buttonAction = candidate;
                    break;
                }
            }
        }
        if (selected == null) throw new NoSuchMethodException("standard screen slotClicked PICKUP");
        selected.setAccessible(true);
        click = selected;
        pickup = buttonAction;
    }

    static boolean isVanillaContainer(Object target) {
        return target != null && target.getClass().getName().startsWith(VANILLA_INVENTORY_PACKAGE)
                && !target.getClass().getName().endsWith(".CreativeModeInventoryScreen");
    }

    static InventoryTouchSplit discover(Object screen, Object game) throws ReflectiveOperationException {
        return new InventoryTouchSplit(screen, game);
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(type.getName() + "." + name);
    }

    record Target(Object screen, Object menu, Object slot, Object original, int size, int index, int[] levels) {}

    Target target(Object game, Object screen, Point point) throws ReflectiveOperationException {
        if (!isVanillaContainer(screen) || !containerScreen.isInstance(screen)) return null;
        Object player = playerField.get(game);
        Object menu = getMenu.invoke(screen);
        if (player == null || menu == null || size(carried.invoke(menu)) != 0) return null;
        Object storage = inventory.invoke(player);
        double x = point.x() - left.getInt(screen);
        double y = point.y() - top.getInt(screen);
        for (Object slot : (List<?>) slots.get(menu)) {
            int sx = slotX.getInt(slot), sy = slotY.getInt(slot);
            if (x < sx - 1 || y < sy - 1 || x >= sx + 17 || y >= sy + 17
                    || !yes(active, slot)) continue;
            // Only plain player-storage slots; skip outputs, armour, offhand and custom slots.
            if (slot.getClass() != slotType || slotContainer.get(slot) != storage) return null;
            int index = slotIndex.getInt(slot);
            int storageIndex = (int) containerIndex.invoke(slot);
            if (storageIndex < 0 || storageIndex >= playerStorageSlots) return null;
            Object stack = item.invoke(slot);
            int size = size(stack);
            if (size < 2 || size > MAX_SAFE_STACK || !yes(mayPlace, slot, stack)
                    || !yes(mayPickup, slot, player)) return null;
            return new Target(screen, menu, slot, copy.invoke(stack), size, index, StackSplit.levels(size));
        }
        return null;
    }

    boolean matches(Target target, int inSlot, int onCursor) throws ReflectiveOperationException {
        if (getMenu.invoke(target.screen) != target.menu || !yes(active, target.slot)) return false;
        return matchesStack(item.invoke(target.slot), target.original, inSlot)
                && matchesStack(carried.invoke(target.menu), target.original, onCursor);
    }

    void pickup(Target target, int button) throws ReflectiveOperationException {
        click.invoke(target.screen, target.slot, target.index, button, pickup);
    }

    private boolean matchesStack(Object value, Object original, int expected) throws ReflectiveOperationException {
        return size(value) == expected && (expected == 0 || yes(sameType, null, value, original));
    }

    private int size(Object value) throws ReflectiveOperationException {
        return (int) count.invoke(value);
    }

    private static boolean yes(Method m, Object receiver, Object... args) throws ReflectiveOperationException {
        return Boolean.TRUE.equals(m.invoke(receiver, args));
    }
}
