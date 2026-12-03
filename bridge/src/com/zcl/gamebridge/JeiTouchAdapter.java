package com.zcl.gamebridge;

import com.zcl.input.InputCoordinates.Point;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Optional adapter for the installed JEI 31.14 client. All calls run on the game thread. */
final class JeiTouchAdapter {
    private final Method runtime, itemOverlay, recipesGui, helpers, displayed, ingredients,
            mouseOver, recipeIngredients, clickContains, typedIngredient, canFocus, focusFactory, createFocus, show;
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
        clickContains = clickable.getMethod("isMouseOver", double.class, double.class);
        focusFactory = helpersType.getMethod("getFocusFactory");
        createFocus = factory.getMethod("createFocus", role, typed);
        show = guiType.getMethod("show", List.class);
        inputRole = role.getField("INPUT").get(null);
        outputRole = role.getField("OUTPUT").get(null);
        stationRole = role.getField("CRAFTING_STATION").get(null);
        recipesScreenType = Class.forName("mezz.jei.gui.recipes.RecipesGui", false, loader);
        recipeIngredients = recipesScreenType.getMethod("getIngredientUnderMouse", double.class, double.class);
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

    record Hit(Object click, Object ingredient) {}

    Hit ingredientAt(Object screen, Point p) {
        try {
            if (isRecipesScreen(screen)) {
                Hit recipe = focusableHit(recipeIngredients, screen, p);
                if (recipe != null) return recipe;
            }
            Object overlay = overlay();
            return overlay != null && Boolean.TRUE.equals(displayed.invoke(overlay))
                    ? focusableHit(ingredients, overlay, p) : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private Hit focusableHit(Method lookup, Object source, Point p) throws ReflectiveOperationException {
        try (Stream<?> hits = (Stream<?>) lookup.invoke(source, p.x(), p.y())) {
            Object click = hits.findFirst().orElse(null);
            if (click == null || !Boolean.TRUE.equals(canFocus.invoke(click))) return null;
            Object typed = typedIngredient.invoke(click);
            return typed == null ? null : new Hit(click, typed);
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

    boolean show(Hit origin, Point at, boolean useMode) {
        try {
            // The recipe slot may cycle between interchangeable ingredients during a tap.
            // Keep the type selected on press, but require release inside the same hit area.
            if (!Boolean.TRUE.equals(clickContains.invoke(origin.click(), at.x(), at.y()))) return false;
            Object actual = currentRuntime();
            if (actual == null) return false;
            Object factory = focusFactory.invoke(helpers.invoke(actual));
            Object focus = createFocus.invoke(factory, useMode ? inputRole : outputRole, origin.ingredient());
            List<?> focuses = useMode
                    ? List.of(focus, createFocus.invoke(factory, stationRole, origin.ingredient())) : List.of(focus);
            show.invoke(recipesGui.invoke(actual), focuses);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }
}
