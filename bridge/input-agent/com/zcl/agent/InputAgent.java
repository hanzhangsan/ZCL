package com.zcl.agent;

import com.zcl.hooks.InputHooks;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.ReturnInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Map;

public final class InputAgent implements ClassFileTransformer {
    private static final String MINECRAFT = "net/minecraft/client/Minecraft";
    private static final String GUI = "net/minecraft/client/gui/Gui";
    private static final String WINDOW = "com/mojang/blaze3d/platform/Window";
    private static final String SDL = "org/lwjgl/sdl/SDLMouse";
    private static final ClassDesc HOOK = ClassDesc.of("com.zcl.hooks.InputHooks");
    private static final MethodTypeDesc CHANGED = MethodTypeDesc.of(
            ConstantDescs.CD_void, ConstantDescs.CD_int, ConstantDescs.CD_Object);
    private static final MethodTypeDesc RELATIVE = MethodTypeDesc.of(
            ConstantDescs.CD_boolean, ConstantDescs.CD_boolean, ConstantDescs.CD_boolean);
    private static final Map<String, String> WINDOW_METHODS = Map.of(
            "onResize", "(II)V", "onFramebufferResize", "(II)V", "setGuiScale", "(I)V");

    public static void premain(String args, Instrumentation instrumentation) {
        try {
            instrumentation.addTransformer(new InputAgent());
        } catch (LinkageError | RuntimeException error) {
            System.err.println("ZCL input agent unavailable: " + error);
        }
    }

    @Override
    public byte[] transform(Module module, ClassLoader loader, String name, Class<?> redefinition,
                            ProtectionDomain domain, byte[] bytes) {
        int flag = switch (name == null ? "" : name) {
            case SDL -> 1;
            case GUI -> 2;
            case WINDOW -> 4;
            case MINECRAFT -> 8;
            default -> 0;
        };
        if (flag == 0 || redefinition != null) return null;
        try {
            ClassLoader resources = loader == null ? ClassLoader.getSystemClassLoader() : loader;
            var hierarchy = ClassHierarchyResolver.ofResourceParsing(resources)
                    .orElse(ClassHierarchyResolver.ofResourceParsing(ClassLoader.getSystemClassLoader())).cached();
            var cf = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(hierarchy));
            var model = cf.parse(bytes);
            int matches = 0;
            for (var method : model.methods()) {
                if (target(name, method.methodName().stringValue(), method.methodType().stringValue())
                        && method.code().isPresent()) matches++;
            }
            if (matches != (flag == 4 ? WINDOW_METHODS.size() : 1)) {
                System.err.println("ZCL input agent signature mismatch: " + name);
                return null;
            }
            int[] sites = {0};
            int[] frameEnds = {0};
            byte[] result = cf.transformClass(model, ClassTransform.transformingMethods(
                    method -> target(name, method.methodName().stringValue(), method.methodType().stringValue()),
                    MethodTransform.transformingCode((builder, element) -> {
                        if (flag == 1 && element instanceof ReturnInstruction ret
                                && ret.opcode() == Opcode.IRETURN) {
                            builder.iload(2).invokestatic(HOOK, "relative", RELATIVE);
                            sites[0]++;
                        } else if ((flag == 2 || flag == 4) && element instanceof ReturnInstruction ret
                                && ret.opcode() == Opcode.RETURN) {
                            builder.iconst_1().aload(0).invokestatic(HOOK, "changed", CHANGED);
                            sites[0]++;
                        }
                        if (flag == 8 && element instanceof ReturnInstruction ret
                                && ret.opcode() == Opcode.RETURN) {
                            builder.iconst_5().aload(0).invokestatic(HOOK, "changed", CHANGED);
                            frameEnds[0]++;
                        }
                        builder.with(element);
                        if (flag == 8 && element instanceof FieldInstruction field
                                && field.opcode() == Opcode.PUTSTATIC
                                && field.owner().asInternalName().equals(MINECRAFT)
                                && field.name().equalsString("fps") && field.type().equalsString("I")) {
                            builder.iconst_2().aload(0).invokestatic(HOOK, "changed", CHANGED);
                            sites[0]++;
                        }
                    })));
            if (sites[0] < matches || (flag == 8 && frameEnds[0] == 0)) {
                System.err.println("ZCL input agent hook site missing: " + name);
                return null;
            }
            InputHooks.installed(flag);
            return result;
        } catch (RuntimeException | LinkageError error) {
            System.err.println("ZCL input agent fell back for " + name + ": " + error);
            return null;
        }
    }

    private static boolean target(String owner, String name, String type) {
        return switch (owner) {
            case SDL -> name.equals("SDL_SetWindowRelativeMouseMode") && type.equals("(JZ)Z");
            case GUI -> name.equals("setScreen") && type.equals("(Lnet/minecraft/client/gui/screens/Screen;)V");
            case WINDOW -> type.equals(WINDOW_METHODS.get(name));
            case MINECRAFT -> name.equals("renderFrame") && type.equals("(Z)V");
            default -> false;
        };
    }
}
