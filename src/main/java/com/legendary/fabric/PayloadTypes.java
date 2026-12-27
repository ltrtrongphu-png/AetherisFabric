package com.legendary.fabric;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * Creates packet payload identifiers across Minecraft's 1.21.x Mojang-mapping
 * rename from ResourceLocation to Identifier. This keeps one source artifact
 * compatible with the supported endpoint versions.
 */
final class PayloadTypes {
    private static final String[] IDENTIFIER_CLASSES = {
        "net.minecraft.resources.Identifier",
        "net.minecraft.resources.ResourceLocation"
    };

    private PayloadTypes() {}

    @SuppressWarnings("unchecked")
    static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> create(String path) {
        ReflectiveOperationException lastFailure = null;

        for (String className : IDENTIFIER_CLASSES) {
            try {
                Class<?> identifierClass = Class.forName(className);
                Method factory = identifierClass.getMethod(
                    "fromNamespaceAndPath", String.class, String.class
                );
                Object identifier = factory.invoke(null, "legendary", path);

                Class<?> typeClass = Class.forName(
                    "net.minecraft.network.protocol.common.custom.CustomPacketPayload$Type"
                );
                Constructor<?> constructor = typeClass.getDeclaredConstructor(identifierClass);
                constructor.setAccessible(true);
                return (CustomPacketPayload.Type<T>) constructor.newInstance(identifier);
            } catch (ReflectiveOperationException exception) {
                lastFailure = exception;
            }
        }

        throw new ExceptionInInitializerError(
            lastFailure != null ? lastFailure : new ClassNotFoundException("Minecraft identifier class not found")
        );
    }
}
