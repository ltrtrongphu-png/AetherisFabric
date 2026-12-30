package com.aetheris.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;
import java.util.Set;

public final class AetherisCommands {
    private AetherisCommands() { }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralCommandNode<CommandSourceStack> root = Commands.literal("aetheris")
                .requires(source -> source.hasPermission(2))
                .executes(ctx -> {
                    success(ctx.getSource(), "Aetheris: /aetheris reload|info|allow|disallow|allowall|list|exportkey");
                    return 1;
                })
                .then(Commands.literal("reload").executes(ctx -> {
                    AetherisRuntime runtime = active(ctx.getSource());
                    if (runtime == null) return 0;
                    try { runtime.reload(); success(ctx.getSource(), "Đã nạp lại cấu hình và allowlist."); }
                    catch (Exception ex) { failure(ctx.getSource(), "Reload thất bại: " + ex.getMessage()); }
                    return 1;
                }))
                .then(Commands.literal("exportkey").executes(ctx -> {
                    AetherisRuntime runtime = active(ctx.getSource());
                    if (runtime == null) return 0;
                    success(ctx.getSource(), "Trust Anchor: " + runtime.identity().trustAnchorLine());
                    success(ctx.getSource(), "Đây là khóa công khai; không chia sẻ server_<keyId>_private.key.");
                    return 1;
                }))
                .then(Commands.literal("list").executes(ctx -> {
                    AetherisRuntime runtime = active(ctx.getSource());
                    if (runtime == null) return 0;
                    runtime.allowlist().snapshot().forEach((id, hashes) -> success(ctx.getSource(), id + ": " + String.join(", ", hashes)));
                    return 1;
                }).then(Commands.argument("modid", StringArgumentType.word()).executes(ctx -> {
                    AetherisRuntime runtime = active(ctx.getSource());
                    if (runtime == null) return 0;
                    String id = StringArgumentType.getString(ctx, "modid").toLowerCase(Locale.ROOT);
                    Set<String> hashes = runtime.allowlist().snapshot().get(id);
                    success(ctx.getSource(), hashes == null ? id + " chưa được duyệt." : id + ": " + String.join(", ", hashes));
                    return 1;
                })))
                .then(Commands.literal("allow").then(Commands.argument("modid", StringArgumentType.word())
                        .then(Commands.argument("hash", StringArgumentType.word()).executes(ctx -> {
                            AetherisRuntime runtime = active(ctx.getSource());
                            if (runtime == null) return 0;
                            String id = StringArgumentType.getString(ctx, "modid");
                            String hash = StringArgumentType.getString(ctx, "hash").toLowerCase(Locale.ROOT);
                            try {
                                boolean changed = runtime.allowlist().allow(id, hash);
                                success(ctx.getSource(), changed ? "Đã thêm " + id + " vào allowlist." : "Mục đã tồn tại.");
                            } catch (Exception ex) { failure(ctx.getSource(), "Không thể allow: " + ex.getMessage()); }
                            return 1;
                        }))))
                .then(Commands.literal("disallow").then(Commands.argument("modid", StringArgumentType.word())
                        .executes(ctx -> {
                            AetherisRuntime runtime = active(ctx.getSource());
                            if (runtime == null) return 0;
                            return disallow(ctx.getSource(), runtime, StringArgumentType.getString(ctx, "modid"), null);
                        }).then(Commands.argument("hash", StringArgumentType.word()).executes(ctx -> {
                            AetherisRuntime runtime = active(ctx.getSource());
                            if (runtime == null) return 0;
                            return disallow(ctx.getSource(), runtime, StringArgumentType.getString(ctx, "modid"),
                                    StringArgumentType.getString(ctx, "hash"));
                        }))))
                .then(Commands.literal("allowall").then(Commands.argument("player", StringArgumentType.word()).executes(ctx -> {
                    AetherisRuntime runtime = active(ctx.getSource());
                    if (runtime == null) return 0;
                    String name = StringArgumentType.getString(ctx, "player");
                    ServerPlayer target = runtime.server().getPlayerList().getPlayerByName(name);
                    if (target == null) failure(ctx.getSource(), "Người chơi không online: " + name);
                    else try {
                        int count = runtime.allowlist().allowAll(runtime.handshake().lastReport(target.getUUID()));
                        success(ctx.getSource(), "Đã thêm " + count + " mục mod.");
                    } catch (Exception ex) { failure(ctx.getSource(), "Không thể allowall: " + ex.getMessage()); }
                    return 1;
                })))
                .then(Commands.literal("info").then(Commands.argument("player", StringArgumentType.word()).executes(ctx -> {
                    AetherisRuntime runtime = active(ctx.getSource());
                    if (runtime == null) return 0;
                    String name = StringArgumentType.getString(ctx, "player");
                    ServerPlayer target = runtime.server().getPlayerList().getPlayerByName(name);
                    if (target == null) failure(ctx.getSource(), "Người chơi không online: " + name);
                    else success(ctx.getSource(), name + ": " + runtime.handshake().status(target.getUUID()));
                    return 1;
                })))
                .build();

        dispatcher.register(root);
        dispatcher.register(Commands.literal("legendary").requires(source -> source.hasPermission(2)).redirect(root));
    }

    private static AetherisRuntime active(CommandSourceStack source) {
        AetherisRuntime runtime = AetherisFabricMod.runtime();
        if (runtime == null) failure(source, "Aetheris chưa khởi tạo xong.");
        return runtime;
    }

    private static int disallow(CommandSourceStack source, AetherisRuntime runtime, String id, String hash) {
        try {
            boolean changed = runtime.allowlist().disallow(id, hash);
            success(source, changed ? "Đã gỡ mục allowlist." : "Không tìm thấy mục allowlist.");
        } catch (Exception ex) { failure(source, "Không thể disallow: " + ex.getMessage()); }
        return 1;
    }

    private static void success(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
    }
    private static void failure(CommandSourceStack source, String text) {
        source.sendFailure(Component.literal(text));
    }
}
