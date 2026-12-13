package com.azuriom.azlink.common.command;

import java.util.Arrays;

/**
 * Why the money of a user is edited: the text written after the amount of /azlink money, and who ran the command (a player,
 * or the plugin which dispatched it from the console, when it can be told).
 */
public final class MoneyReason {

    private static final String[] SERVER_PACKAGES = {
            "com.azuriom.", "org.bukkit.", "io.papermc.", "com.destroystokyo.", "org.spigotmc.", "org.purpurmc.",
            "net.minecraft.", "com.mojang.", "java.", "javax.", "jdk.", "sun.", "com.velocitypowered.", "net.md_5.",
            "ca.spottedleaf.", "org.bxteam.", "gg.pufferfish.",
    };

    private final String text;
    private final String caller;

    private MoneyReason(String text, String caller) {
        this.text = text;
        this.caller = caller;
    }

    static MoneyReason of(CommandSender sender, String[] args) {
        String text = args.length > 4 ? String.join(" ", Arrays.copyOfRange(args, 4, args.length)).trim() : "";

        return new MoneyReason(text.isEmpty() ? null : text, findCaller(sender));
    }

    /**
     * The same reason followed by « (refund) », for the money given back after a payment which could not be completed.
     */
    public MoneyReason refund() {
        return new MoneyReason(this.text != null ? this.text + " (refund)" : "refund", this.caller);
    }

    /**
     * A reason made of the given text (what follows the amount, without the options of {@code /azlink money take}).
     */
    static MoneyReason of(CommandSender sender, String text) {
        String trimmed = text == null ? "" : text.trim();

        return new MoneyReason(trimmed.isEmpty() ? null : trimmed, findCaller(sender));
    }

    public static MoneyReason ofText(String text, String caller) {
        return new MoneyReason(text, caller);
    }

    public String getText() {
        return this.text;
    }

    public String getCaller() {
        return this.caller;
    }

    private static String findCaller(CommandSender sender) {
        if (!"CONSOLE".equalsIgnoreCase(sender.getName())) {
            return sender.getName();
        }

        for (StackTraceElement element : Thread.currentThread().getStackTrace()) {
            String name = element.getClassName();

            if (name.indexOf('.') > 0 && Arrays.stream(SERVER_PACKAGES).noneMatch(name::startsWith)) {
                return pluginName(name);
            }
        }

        // Typed in the console, or run by another command (vanilla runs it after the command which asked for it)
        return null;
    }

    // com.extendedclip.deluxemenus.action.ClickActionTask -> deluxemenus, fr.skyhand.shcrates.Crates -> shcrates
    private static String pluginName(String className) {
        String[] parts = className.split("[.]");

        return parts.length > 3 ? parts[2] : parts[parts.length - 2];
    }
}
