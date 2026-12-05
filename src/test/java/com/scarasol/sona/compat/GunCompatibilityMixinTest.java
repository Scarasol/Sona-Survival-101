package com.scarasol.sona.compat;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GunCompatibilityMixinTest {
    @Test
    void sbwGunSound() throws IOException {
        checkMixin("sbw/GunItemMixin");
    }

    @Test
    void sbwVehicleFire() throws IOException {
        checkMixin("sbw/VehicleFireMessageMixin");
    }

    @Test
    void taczGunSound() throws IOException {
        checkMixin("tacz/ModernKineticGunScriptAPIMixin");
    }

    @Test
    void taczAttachments() throws IOException {
        checkMixin("tacz/TACZAttachmentRenderMixin");
    }

    @Test
    void taczGunRendering() throws IOException {
        checkMixin("tacz/TACZGunItemRendererWrapperMixin");
    }

    @Test
    void taczPartAlpha() throws IOException {
        checkMixin("tacz/TACZBedrockPartMixin");
    }

    // Read class resources rather than loading Minecraft classes in the JUnit JVM.
    private static void checkMixin(String name) throws IOException {
        ClassNode mixin = readClass("com/scarasol/sona/mixin/" + name);
        AnnotationNode definition = annotations(mixin.visibleAnnotations, mixin.invisibleAnnotations).stream()
                .filter(annotation -> annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;"))
                .findFirst().orElseThrow();
        List<Type> targets = value(definition, "value");
        assertEquals(1, targets.size(), name);
        ClassNode target = readClass(targets.get(0).getInternalName());
        int checked = 0;
        for (MethodNode handler : mixin.methods) {
            for (AnnotationNode injector : annotations(handler.visibleAnnotations, handler.invisibleAnnotations)) {
                if (!List.of("Inject", "ModifyArg", "ModifyVariable", "WrapOperation").stream()
                        .anyMatch(kind -> injector.desc.endsWith("/" + kind + ";"))) {
                    continue;
                }
                List<String> selectors = value(injector, "method");
                for (String selector : selectors) {
                    String context = name + "." + handler.name + " -> " + selector;
                    List<MethodNode> methods = target.methods.stream()
                            .filter(method -> selector.equals(method.name) || selector.equals(method.name + method.desc))
                            .toList();
                    assertEquals(1, methods.size(), context);
                    MethodNode method = methods.get(0);
                    Object at = value(injector, "at");
                    List<?> points = at instanceof List<?> list ? list : List.of(at);
                    for (Object point : points) {
                        checkPoint(method, handler, injector, (AnnotationNode) point, context);
                        checked++;
                    }
                }
            }
        }
        assertTrue(checked > 0, name + " must have checked injection points");
    }

    private static void checkPoint(MethodNode method, MethodNode handler, AnnotationNode injector,
                                   AnnotationNode at, String context) {
        assertEquals(method.access & Opcodes.ACC_STATIC, handler.access & Opcodes.ACC_STATIC,
                context + " static modifier");
        String kind = value(at, "value");
        if ("INVOKE".equals(kind)) {
            String target = value(at, "target");
            List<MethodInsnNode> calls = Arrays.stream(method.instructions.toArray())
                    .filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast)
                    .filter(call -> target.equals("L" + call.owner + ";" + call.name + call.desc))
                    .toList();
            assertFalse(calls.isEmpty(), context + " is missing " + target);
            Integer ordinal = value(at, "ordinal");
            if (ordinal != null && ordinal >= 0) {
                assertTrue(ordinal < calls.size(), context + " invocation ordinal");
            }
            if (injector.desc.endsWith("/WrapOperation;")) {
                MethodInsnNode call = calls.get(0);
                List<Type> arguments = new ArrayList<>();
                if (call.getOpcode() != Opcodes.INVOKESTATIC) {
                    arguments.add(Type.getObjectType(call.owner));
                }
                arguments.addAll(List.of(Type.getArgumentTypes(call.desc)));
                arguments.add(Type.getObjectType("com/llamalad7/mixinextras/injector/wrapoperation/Operation"));
                assertArrayEquals(arguments.toArray(Type[]::new), Type.getArgumentTypes(handler.desc), context);
                assertEquals(Type.getReturnType(call.desc), Type.getReturnType(handler.desc), context);
            } else if (injector.desc.endsWith("/ModifyArg;")) {
                int index = value(injector, "index");
                Type argument = Type.getArgumentTypes(calls.get(0).desc)[index];
                assertArrayEquals(new Type[]{argument}, Type.getArgumentTypes(handler.desc), context);
                assertEquals(argument, Type.getReturnType(handler.desc), context);
            }
        } else {
            assertTrue("HEAD".equals(kind) || "TAIL".equals(kind), context + " unsupported point " + kind);
        }
        if (injector.desc.endsWith("/Inject;")) {
            checkCallback(method, handler, kind, context);
        } else if (injector.desc.endsWith("/ModifyVariable;")) {
            Type[] arguments = Type.getArgumentTypes(handler.desc);
            Type[] targetArguments = Type.getArgumentTypes(method.desc);
            assertTrue(arguments.length > 0 && arguments.length <= targetArguments.length + 1, context);
            assertEquals(arguments[0], Type.getReturnType(handler.desc), context);
            assertArrayEquals(Arrays.copyOf(targetArguments, arguments.length - 1),
                    Arrays.copyOfRange(arguments, 1, arguments.length), context + " captured target arguments");
            assertEquals(Boolean.TRUE, value(injector, "argsOnly"), context);
            int ordinal = value(injector, "ordinal");
            assertTrue(Arrays.stream(targetArguments)
                    .filter(arguments[0]::equals).count() > ordinal, context);
        }
    }

    private static void checkCallback(MethodNode method, MethodNode handler, String point, String context) {
        Type[] arguments = Type.getArgumentTypes(method.desc);
        Type[] callback = Type.getArgumentTypes(handler.desc);
        assertTrue(callback.length > arguments.length, context);
        assertArrayEquals(arguments, Arrays.copyOf(callback, arguments.length), context);
        String info = Type.VOID_TYPE.equals(Type.getReturnType(method.desc))
                ? "CallbackInfo" : "CallbackInfoReturnable";
        assertEquals(Type.getObjectType("org/spongepowered/asm/mixin/injection/callback/" + info),
                callback[arguments.length], context);
        if (callback.length == arguments.length + 1) {
            return;
        }
        assertEquals("TAIL", point, context + " local capture needs a checked live-local scope");
        AbstractInsnNode tail = method.instructions.getLast();
        while (tail.getOpcode() != Opcodes.RETURN) {
            tail = tail.getPrevious();
        }
        int tailIndex = method.instructions.indexOf(tail);
        int firstLocal = ((method.access & Opcodes.ACC_STATIC) == 0 ? 1 : 0)
                + Arrays.stream(arguments).mapToInt(Type::getSize).sum();
        List<Type> locals = method.localVariables.stream()
                .filter(local -> local.index >= firstLocal
                        && method.instructions.indexOf(local.start) <= tailIndex
                        && method.instructions.indexOf(local.end) > tailIndex)
                .sorted(Comparator.comparingInt((LocalVariableNode local) -> local.index))
                .map(local -> Type.getType(local.desc)).toList();
        Type[] captured = Arrays.copyOfRange(callback, arguments.length + 1, callback.length);
        assertTrue(locals.size() >= captured.length, context + " local capture exceeds live locals");
        assertArrayEquals(locals.subList(0, captured.length).toArray(Type[]::new), captured, context);
    }

    @SafeVarargs
    private static List<AnnotationNode> annotations(List<AnnotationNode>... groups) {
        List<AnnotationNode> annotations = new ArrayList<>();
        for (List<AnnotationNode> group : groups) {
            if (group != null) {
                annotations.addAll(group);
            }
        }
        return annotations;
    }

    @SuppressWarnings("unchecked")
    private static <T> T value(AnnotationNode annotation, String key) {
        if (annotation.values != null) {
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (key.equals(annotation.values.get(i))) {
                    return (T) annotation.values.get(i + 1);
                }
            }
        }
        return null;
    }

    private static ClassNode readClass(String name) throws IOException {
        try (InputStream input = GunCompatibilityMixinTest.class.getClassLoader().getResourceAsStream(name + ".class")) {
            assertNotNull(input, name);
            ClassNode node = new ClassNode();
            new ClassReader(input).accept(node, 0);
            return node;
        }
    }
}
