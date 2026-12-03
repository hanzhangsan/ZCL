package com.zcl.gamebridge;

import com.zcl.input.InputCoordinates.Point;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/** Optional adapter for the installed JEI 31.14 client. All calls run on the game thread. */
final class JeiTouchAdapter {
    private final Method runtime, itemOverlay, recipesGui, helpers, displayed, ingredients,
            mouseOver, typedIngredient, canFocus, focusFactory, createFocus, show;
    private final Object inputRole, outputRole, stationRole;
    private final Class<?> recipesScreenType;
    private final Method recipesArea, areaX, leftExtra;

    private JeiTouchAdapter(ClassLoader loader) throws ReflectiveOperationException {
        Class<?> internal = Class.forName("mezz.jei.common.Internal", false, loader);
        Class<?> api = Class.forName("mezz.jei.api.runtime.IJeiRuntime", false, loader);
        Class<?> overlay = Class.forName("mezz.jei.gui.overlay.IngredientListOverlay", false, loader);
        Class<?> clickable = Class.forName("mezz.jei.gui.input.IClickableIngredientInternal", false, loader);
        Class<?> typed = Class.forName("mezz.jei.api.ingredients.ITypedIngredient", false, loader);
        Class<?> helpersType = Class.forName("mezz.jei.api.helpers.IJeiHelpers", false, loader);
        Class<?> guiType = Class.forName("mezz.jei.api.runtime.IRecipesGui", false, loader);
        Class<?> factory = Class.forName("mezz.jei.api.recipe.IFocusFactory", false, loader);
        Class<?> role = Class.forName("mezz.jei.api.recipe.RecipeIngredientRole", false, loader);
        runtime = internal.getMethod("getOptionalJeiRuntime");
        itemOverlay = api.getMethod("getIngredientListOverlay");
        recipesGui = api.getMethod("getRecipesGui");
        helpers = api.getMethod("getJeiHelpers");
        displayed = overlay.getMethod("isListDisplayed");
        ingredients = overlay.getMethod("getIngredientUnderMouse", double.class, double.class);
        mouseOver = overlay.getMethod("isMouseOver", double.class, double.class);
        typedIngredient = clickable.getMethod("getTypedIngredient");
        canFocus = clickable.getMethod("canClickToFocus");
        focusFactory = helpersType.getMethod("getFocusFactory");
        createFocus = factory.getMethod("createFocus", role, typed);
        show = guiType.getMethod("show", List.class);
        inputRole = role.getField("INPUT").get(null);
        outputRole = role.getField("OUTPUT").get(null);
        stationRole = role.getField("CRAFTING_STATION").get(null);
        recipesScreenType = Class.forName("mezz.jei.gui.recipes.RecipesGui", false, loader);
        recipesArea = recipesScreenType.getMethod("getArea");
        areaX = recipesArea.getReturnType().getMethod("getX");
        leftExtra = recipesScreenType.getMethod("getLeftSideExtraWidth");
    }

    static JeiTouchAdapter discover(ClassLoader loader) {
        try {
            return new JeiTouchAdapter(loader);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private Object currentRuntime() throws ReflectiveOperationException {
        return ((Optional<?>) runtime.invoke(null)).orElse(null);
    }

    private Object overlay() throws ReflectiveOperationException {
        Object current = currentRuntime();
        return current == null ? null : itemOverlay.invoke(current);
    }

    boolean isRecipesScreen(Object screen) {
        return recipesScreenType.isInstance(screen);
    }

    int recipesLeft(Object screen) {
        try {
            Object area = recipesArea.invoke(screen);
            return area == null ? -1 : Math.max(0, (int) areaX.invoke(area) - (int) leftExtra.invoke(screen));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return -1;
        }
    }

    boolean visible() {
        try {
            Object overlay = overlay();
            return overlay != null && Boolean.TRUE.equals(displayed.invoke(overlay));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    Object ingredientAt(Point p) {
        try {
            Object overlay = overlay();
            if (overlay == null || !Boolean.TRUE.equals(displayed.invoke(overlay))) return null;
            try (Stream<?> hits = (Stream<?>) ingredients.invoke(overlay, p.x(), p.y())) {
                Object click = hits.findFirst().orElse(null);
                return click != null && Boolean.TRUE.equals(canFocus.invoke(click)) ? typedIngredient.invoke(click) : null;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    boolean overlayHit(Point p) {
        try {
            Object overlay = overlay();
            return overlay != null && Boolean.TRUE.equals(mouseOver.invoke(overlay, p.x(), p.y()));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    boolean show(Object origin, Point at, boolean useMode) {
        if (!Objects.equals(origin, ingredientAt(at))) return false;
        try {
            Object actual = currentRuntime();
            if (actual == null) return false;
            Object factory = focusFactory.invoke(helpers.invoke(actual));
            Object focus = createFocus.invoke(factory, useMode ? inputRole : outputRole, origin);
            List<?> focuses = useMode ? List.of(focus, createFocus.invoke(factory, stationRole, origin)) : List.of(focus);
            show.invoke(recipesGui.invoke(actual), focuses);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }
}
