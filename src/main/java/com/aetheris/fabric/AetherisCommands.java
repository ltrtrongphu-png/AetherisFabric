package com.aetheris.fabric;

import com.aetheris.core.AllowlistViolation;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Brigadier command tree. /aetheris is primary; /legendary and older aliases remain compatible. */
public final class AetherisCommands {
    private static final List<String> ROOTS = List.of("aetheris", "legendary", "lg", "laddon", "modguard");

    private AetherisCommands() {
    }

    public static void register(AetherisFabricMod mod) {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            for (String root : ROOTS) {
                registerRoot(dispatcher, root, mod);
            }
        });
    }

    private static void registerRoot(CommandDispatcher<CommandSourceStack> dispatcher,
                                     String rootName, AetherisFabricMod mod) {
        var staff = Commands.literal("staff")
                .then(Commands.literal("add")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(context -> setStaff(context, mod, true))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(context -> setStaff(context, mod, false))));

        var bypass = Commands.literal("bypass")
                .then(Commands.literal("add")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(context -> setBypass(context, mod, true))))
                .then(Commands.literal("remove")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(context -> setBypass(context, mod, false))));

        dispatcher.register(Commands.literal(rootName)
                .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_MODERATOR))
                .executes(context -> {
                    reply(context, "Aetheris commands: reload, info <player>, allow, disallow, allowall, list, exportkey, staff, bypass");
                    return 1;
                })
                .then(Commands.literal("reload").executes(context -> {
                    try {
                        mod.reload();
                        reply(context, "Aetheris config and allowlist reloaded.");
                        return 1;
                    } catch (IOException ex) {
                        reply(context, "Reload failed: " + ex.getMessage());
                        return 0;
                    }
                }))
                .then(Commands.literal("exportkey").executes(context -> {
                    reply(context, "Trust anchor (public key only): " + mod.identity().trustAnchorLine());
                    reply(context, "Keep config/aetheris/keys/server_" + mod.identity().keyId()
                            + "_private.key secret. Do not share it.");
                    return 1;
                }))
                .then(Commands.literal("list").executes(context -> {
                    Map<String, Set<String>> entries = mod.allowlist().snapshot();
                    if (entries.isEmpty()) {
                        reply(context, "Aetheris allowlist is empty.");
                    } else {
                        reply(context, "Allowlist (" + entries.size() + " mod IDs):");
                        entries.forEach((id, hashes) -> reply(context, " - " + id + ": " + String.join(", ", hashes)));
                    }
                    return 1;
                }))
                .then(Commands.literal("info")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(context -> info(context, mod))))
                .then(Commands.literal("allow")
                        .then(Commands.argument("modid", StringArgumentType.word())
                                .then(Commands.argument("hash", StringArgumentType.word())
                                        .executes(context -> allow(context, mod)))))
                .then(Commands.literal("disallow")
                        .then(Commands.argument("modid", StringArgumentType.word())
                                .executes(context -> disallow(context, mod, null))
                                .then(Commands.argument("hash", StringArgumentType.word())
                                        .executes(context -> disallow(context, mod,
                                                StringArgumentType.getString(context, "hash"))))))
                .then(Commands.literal("allowall")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .executes(context -> allowAll(context, mod))))
                .then(staff)
                .then(bypass));
    }

    private static int info(CommandContext<CommandSourceStack> context, AetherisFabricMod mod) {
        String name = StringArgumentType.getString(context, "player");
        ServerPlayer player = context.getSource().getServer().getPlayerList().getPlayerByName(name);
        if (player == null) {
            reply(context, "Player is not online: " + name);
            return 0;
        }
        UUID id = player.getUUID();
        AetherisFabricMod.PlayerReport report = mod.getReport(id);
        String state = mod.config().isBypassed(id) ? "BYPASS"
                : mod.isRestricted(id) ? "PENDING" : "VERIFIED";
        if (report == null) {
            reply(context, player.getName().getString() + " [" + state + "]: no valid client report yet.");
            return 1;
        }
        List<AllowlistViolation> violations = mod.allowlist().evaluate(report.entries());
        reply(context, player.getName().getString() + " [" + state + "]: "
                + report.entries().size() + " mods, " + violations.size()
                + " not allowlisted (client " + report.modVersion() + ").");
        for (AllowlistViolation finding : violations.stream().limit(40).toList()) {
            var entry = finding.entry();
            reply(context, " - " + entry.modId() + " " + entry.version() + " ["
                    + finding.verdict() + "] " + entry.sha256Hex());
        }
        return 1;
    }

    private static int allow(CommandContext<CommandSourceStack> context, AetherisFabricMod mod) {
        String modId = StringArgumentType.getString(context, "modid").toLowerCase(Locale.ROOT);
        String hash = StringArgumentType.getString(context, "hash").toLowerCase(Locale.ROOT);
        try {
            boolean changed = mod.addAllowlist(modId, hash);
            reply(context, changed ? "Allowlisted " + modId + " (" + hash + ")."
                    : modId + " already has this allowlist entry.");
            return 1;
        } catch (IOException | IllegalArgumentException ex) {
            reply(context, "Could not update allowlist: " + ex.getMessage());
            return 0;
        }
    }

    private static int disallow(CommandContext<CommandSourceStack> context, AetherisFabricMod mod, String hash) {
        String modId = StringArgumentType.getString(context, "modid").toLowerCase(Locale.ROOT);
        if (hash != null) hash = hash.toLowerCase(Locale.ROOT);
        try {
            boolean changed = mod.removeAllowlist(modId, hash);
            reply(context, changed ? "Removed allowlist entry for " + modId + "."
                    : "No matching allowlist entry for " + modId + ".");
            return 1;
        } catch (IOException | IllegalArgumentException ex) {
            reply(context, "Could not update allowlist: " + ex.getMessage());
            return 0;
        }
    }

    private static int allowAll(CommandContext<CommandSourceStack> context, AetherisFabricMod mod) {
        String name = StringArgumentType.getString(context, "player");
        ServerPlayer player = context.getSource().getServer().getPlayerList().getPlayerByName(name);
        if (player == null) {
            reply(context, "Player is not online: " + name);
            return 0;
        }
        try {
            int count = mod.allowAll(player.getUUID());
            if (count < 0) {
                reply(context, player.getName().getString() + " has not submitted a valid report yet.");
                return 0;
            }
            reply(context, "Added " + count + " allowlist entries from " + player.getName().getString() + ".");
            return 1;
        } catch (IOException ex) {
            reply(context, "Could not persist allowlist: " + ex.getMessage());
            return 0;
        }
    }

    private static int setStaff(CommandContext<CommandSourceStack> context, AetherisFabricMod mod, boolean enabled) {
        return updateUuidSetting(context, mod, enabled, true);
    }

    private static int setBypass(CommandContext<CommandSourceStack> context, AetherisFabricMod mod, boolean enabled) {
        return updateUuidSetting(context, mod, enabled, false);
    }

    private static int updateUuidSetting(CommandContext<CommandSourceStack> context,
                                         AetherisFabricMod mod, boolean enabled, boolean staff) {
        String name = StringArgumentType.getString(context, "player");
        ServerPlayer player = context.getSource().getServer().getPlayerList().getPlayerByName(name);
        if (player == null) {
            reply(context, "Player must be online to resolve UUID: " + name);
            return 0;
        }
        try {
            if (staff) mod.config().setStaff(player.getUUID(), enabled);
            else mod.config().setBypass(player.getUUID(), enabled);
            reply(context, (staff ? "Staff notification" : "Handshake bypass")
                    + (enabled ? " enabled for " : " removed for ") + player.getName().getString() + ".");
            return 1;
        } catch (IOException ex) {
            reply(context, "Could not save Aetheris config: " + ex.getMessage());
            return 0;
        }
    }

    private static void reply(CommandContext<CommandSourceStack> context, String message) {
        context.getSource().sendSuccess(() -> Component.literal(message), false);
    }
}
