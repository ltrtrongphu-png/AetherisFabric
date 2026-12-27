package com.legendary.fabric;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.MappingResolver;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Builds a CustomPacketPayload.Type without hard-coding Mojang's mapped
 * ResourceLocation/Identifier class name. Both names map to intermediary
 * class_2960 for Minecraft 1.21.4 through 1.21.11.
 *
 * MappingResolver is important here: literal Class.forName names are not
 * remapped by Loom, while intermediary class/method identifiers are stable
 * across the supported obfuscated releases.
 */
final class PayloadTypes {
    private static final String INTERMEDIARY_NAMESPACE = "intermediary";
    private static final String IDENTIFIER_OWNER = "net.minecraft.class_2960";
    private static final String IDENTIFIER_FACTORY = "method_60655";
    private static final String IDENTIFIER_FACTORY_DESCRIPTOR =
        "(Ljava/lang/String;Ljava/lang/String;)Lnet/minecraft/class_2960;";

    private PayloadTypes() {
    }

    @SuppressWarnings("unchecked")
    static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> create(String path) {
        try {
            MappingResolver mappings = FabricLoader.getInstance().getMappingResolver();

            String identifierClassName = mappings.mapClassName(
                INTERMEDIARY_NAMESPACE, IDENTIFIER_OWNER
            );
            String factoryName = mappings.mapMethodName(
                INTERMEDIARY_NAMESPACE,
                IDENTIFIER_OWNER,
                IDENTIFIER_FACTORY,
                IDENTIFIER_FACTORY_DESCRIPTOR
            );

            Class<?> identifierClass = Class.forName(identifierClassName);
            Method factory = identifierClass.getMethod(
                factoryName, String.class, String.class
            );
            Object identifier = factory.invoke(null, "legendary", path);

            Constructor<?> constructor = CustomPacketPayload.Type.class
                .getDeclaredConstructor(identifierClass);
            constructor.setAccessible(true);

            return (CustomPacketPayload.Type<T>) constructor.newInstance(identifier);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
