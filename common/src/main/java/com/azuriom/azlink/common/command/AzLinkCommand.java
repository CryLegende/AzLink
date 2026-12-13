package com.azuriom.azlink.common.command;

import com.azuriom.azlink.common.AzLinkPlugin;
import com.azuriom.azlink.common.chat.TextColor;
import com.azuriom.azlink.common.chat.TextComponent;
import com.azuriom.azlink.common.data.UserInfo;
import com.azuriom.azlink.common.network.NetworkBridge;
import com.azuriom.azlink.common.users.MoneyAction;
import com.azuriom.azlink.common.users.MoneyTaker;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class AzLinkCommand {

    private static final List<String> COMPLETIONS = Arrays.asList("status", "setup", "fetch", "money", "port");

    private static final String TAKE_USAGE = "Usage: /azlink money take <player> <amount> [reason] [-then <command>] [-else <command>]";

    protected final AzLinkPlugin plugin;

    public AzLinkCommand(AzLinkPlugin plugin) {
        this.plugin = plugin;
    }

    public void execute(CommandSender sender, String[] args) {
        if (!sender.hasPermission("azlink.admin")) {
            String version = this.plugin.getPlatform().getPluginVersion();
            sender.sendMessage(
                    TextComponent.text("AzLink v" + version, TextColor.BLUE)
                            .append(TextComponent.text(". Website: ", TextColor.GRAY))
                            .append(TextComponent.link("https://azuriom.com").color(TextColor.BLUE))
            );
            sender.sendMessage(TextComponent.text("You don't have the permission to use this command.", TextColor.RED));
            return;
        }

        if (args.length == 0) {
            sendUsage(sender);
            return;
        }

        if (args[0].equalsIgnoreCase("setup")) {
            if (args.length < 3) {
                sender.sendMessage(
                        TextComponent.text("You must first add this server in your Azuriom admin dashboard, in the 'Servers' section.", TextColor.GOLD)
                );
                return;
            }

            this.plugin.getScheduler().executeAsync(() -> setup(sender, args[1], args[2]));
            return;
        }

        if (args[0].equalsIgnoreCase("status")) {
            showStatus(sender);
            return;
        }

        if (args[0].equalsIgnoreCase("money")) {
            try {
                editMoney(sender, args);
            } catch (NumberFormatException e) {
                sender.sendMessage(TextComponent.text("'" + args[3] + "' is not a valid number !", TextColor.RED));
            }
            return;
        }

        if (args[0].equalsIgnoreCase("fetch")) {
            this.plugin.fetch()
                    .thenRun(() -> sender.sendMessage(TextComponent.text("Data has been fetched successfully.", TextColor.GOLD)))
                    .exceptionally(ex -> {
                        sender.sendMessage(TextComponent.text("Unable to fetch data: " + ex.getMessage(), TextColor.RED));
                        return null;
                    });
            return;
        }

        if (args[0].equalsIgnoreCase("port")) {
            if (args.length < 2) {
                sender.sendMessage(TextComponent.text("Usage: /azlink port <port>", TextColor.RED));
                return;
            }

            int port;

            try {
                port = Integer.parseInt(args[1]);
            } catch (NumberFormatException e) {
                sender.sendMessage(TextComponent.text("'" + args[1] + "' is not a valid port !", TextColor.RED));
                return;
            }

            if (port < 1 || port > 65535) {
                sender.sendMessage(TextComponent.text("The port must be between 1 and 65535", TextColor.RED));
                return;
            }

            this.plugin.getConfig().setHttpPort(port);

            try {
                this.plugin.restartHttpServer();

                sender.sendMessage(TextComponent.text("HTTP server started on port " + port, TextColor.GREEN));
            } catch (Exception e) {
                String info = e.getMessage() + " - " + e.getClass().getName();
                sender.sendMessage(TextComponent.text("An error occurred while starting the HTTP server: " + info, TextColor.RED));
                this.plugin.getLogger().error("Error while starting the HTTP server", e);
                return;
            }

            saveConfig(sender);

            return;
        }

        sendUsage(sender);
    }

    public List<String> tabComplete(CommandSender sender, String[] args) {
        if (!sender.hasPermission("azlink.admin")) {
            return Collections.emptyList();
        }

        if (args.length == 1) {
            return COMPLETIONS.stream()
                    .filter(s -> startsWithIgnoreCase(s, args[0]))
                    .collect(Collectors.toList());
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("money")) {
            return Stream.concat(Arrays.stream(MoneyAction.values()).map(Enum::toString), Stream.of("take"))
                    .filter(s -> startsWithIgnoreCase(s, args[1]))
                    .collect(Collectors.toList());
        }

        if (args.length > 4 && args[0].equalsIgnoreCase("money") && args[1].equalsIgnoreCase("take")
                && args[args.length - 1].startsWith("-")) {
            return Stream.of("-then", "-else")
                    .filter(s -> startsWithIgnoreCase(s, args[args.length - 1]))
                    .collect(Collectors.toList());
        }

        if (args.length == 3 && args[0].equalsIgnoreCase("money")) {
            return this.plugin.getPlatform().getOnlinePlayers()
                    .map(CommandSender::getName)
                    .filter(name -> startsWithIgnoreCase(name, args[2]))
                    .collect(Collectors.toList());
        }

        return Collections.emptyList();
    }

    public void editMoney(CommandSender sender, String[] args) throws NumberFormatException {
        if (args.length > 1 && args[1].equalsIgnoreCase("take")) {
            takeMoney(sender, args);
            return;
        }

        MoneyAction action;

        if (args.length < 4 || (action = MoneyAction.fromString(args[1])) == null) {
            sender.sendMessage(TextComponent.text("Usage: /azlink money <add|remove|set|take> <player> <amount> [reason]", TextColor.RED));
            return;
        }

        double amount = Double.parseDouble(args[3]);
        MoneyReason reason = MoneyReason.of(sender, args);
        Optional<UserInfo> user = this.plugin.getUserManager().getUserByName(args[2]);

        if (amount <= 0) {
            sender.sendMessage(TextComponent.text("The amount must be positive.", TextColor.RED));
            return;
        }

        if (user.isPresent()) {
            editMoney(sender, user.get(), action, amount, reason);
            return;
        }

        String name = args[2];

        if (!isOnline(name)) {
            sendUnknownPlayer(sender, name);
            return;
        }

        // The player may have joined after the last data fetch, refresh the users before giving up
        MoneyAction moneyAction = action;

        this.plugin.fetch().whenComplete((v, ex) -> {
            Optional<UserInfo> fetchedUser = this.plugin.getUserManager().getUserByName(name);

            if (fetchedUser.isPresent()) {
                editMoney(sender, fetchedUser.get(), moneyAction, amount, reason);
            } else {
                sendUnknownPlayer(sender, name);
            }
        });
    }

    /**
     * /azlink money take &lt;player&gt; &lt;amount&gt; [reason] [-then &lt;command&gt;] [-else &lt;command&gt;]
     * <p>
     * Takes exactly the amount or nothing, then runs the {@code -then} command (paid) or the {@code -else} command (not
     * paid, whatever the cause) from the console, on the main thread of the server, after the answer of the website.
     */
    private void takeMoney(CommandSender sender, String[] args) throws NumberFormatException {
        if (args.length < 4) {
            sender.sendMessage(TextComponent.text(TAKE_USAGE, TextColor.RED));
            return;
        }

        double amount = Double.parseDouble(args[3]);

        if (Double.isNaN(amount) || Double.isInfinite(amount) || amount <= 0) {
            sender.sendMessage(TextComponent.text("The amount must be positive.", TextColor.RED));
            return;
        }

        StringBuilder reasonText = new StringBuilder();
        StringBuilder thenCommand = new StringBuilder();
        StringBuilder elseCommand = new StringBuilder();
        StringBuilder current = reasonText;

        for (int i = 4; i < args.length; i++) {
            if (args[i].equalsIgnoreCase("-then")) {
                current = thenCommand.length() == 0 ? thenCommand : new StringBuilder();
                continue;
            }

            if (args[i].equalsIgnoreCase("-else")) {
                current = elseCommand.length() == 0 ? elseCommand : new StringBuilder();
                continue;
            }

            if (current.length() > 0) {
                current.append(' ');
            }

            current.append(args[i]);
        }

        String name = args[2];
        MoneyReason reason = MoneyReason.of(sender, reasonText.toString());
        String then = thenCommand.toString();
        String otherwise = elseCommand.toString();

        Optional<UserInfo> user = this.plugin.getUserManager().getUserByName(name);

        if (user.isPresent()) {
            takeMoney(sender, user.get(), amount, reason, then, otherwise);
            return;
        }

        if (!isOnline(name)) {
            sendUnknownPlayer(sender, name);
            runConsoleCommand(otherwise);
            return;
        }

        // The player may have joined after the last data fetch, refresh the users before giving up
        this.plugin.fetch().whenComplete((v, ex) -> {
            Optional<UserInfo> fetchedUser = this.plugin.getUserManager().getUserByName(name);

            if (fetchedUser.isPresent()) {
                takeMoney(sender, fetchedUser.get(), amount, reason, then, otherwise);
            } else {
                sendUnknownPlayer(sender, name);
                runConsoleCommand(otherwise);
            }
        });
    }

    private void takeMoney(CommandSender sender, UserInfo user, double amount, MoneyReason reason, String then, String otherwise) {
        this.plugin.getUserManager().takeMoney(user, amount, reason).thenAccept(result -> {
            if (result.isPaid()) {
                sender.sendMessage(TextComponent.text("Took " + amount + " from " + user.getName() + ".", TextColor.GREEN));
                sender.sendMessage(TextComponent.text("New balance: " + result.getBalance(), TextColor.GREEN));
                runConsoleCommand(then);
                return;
            }

            if (result.getError() != null) {
                sender.sendMessage(TextComponent.text("Unable to take money, nothing is considered paid: " + result.getError(), TextColor.RED));
            } else {
                String refund = result.getTaken() > 0
                        ? "nothing kept (" + result.getTaken() + " taken, " + result.getRefunded() + " given back)"
                        : "nothing was taken";
                sender.sendMessage(TextComponent.text(user.getName() + " does not have " + amount + ", " + refund + ".", TextColor.RED));
                sender.sendMessage(TextComponent.text("Balance: " + result.getBalance(), TextColor.RED));
            }

            runConsoleCommand(otherwise);
        });
    }

    private void runConsoleCommand(String command) {
        if (command == null || command.trim().isEmpty()) {
            return;
        }

        String toRun = command.trim();

        if (toRun.startsWith("/")) {
            toRun = toRun.substring(1);
        }

        String line = toRun;

        this.plugin.getScheduler().executeSync(() -> {
            try {
                this.plugin.getPlatform().dispatchConsoleCommand(line);
            } catch (RuntimeException e) {
                this.plugin.getLogger().error("Error while running '" + line + "' after /azlink money take", e);
            }
        });
    }

    private boolean isOnline(String name) {
        if (this.plugin.getPlatform().getOnlinePlayers().anyMatch(player -> player.getName().equalsIgnoreCase(name))) {
            return true;
        }

        NetworkBridge network = this.plugin.getNetworkBridge();

        return network != null && network.isOnline(name);
    }

    private void sendUnknownPlayer(CommandSender sender, String name) {
        sender.sendMessage(TextComponent.text("Unable to find player '" + name + "', please try again in few seconds or use '/azlink fetch'.", TextColor.RED));
    }

    private void editMoney(CommandSender sender, UserInfo user, MoneyAction action, double amount, MoneyReason reason) {
        this.plugin.getUserManager().editMoney(user, action, amount, reason)
                .thenAccept(u -> {
                    sender.sendMessage(TextComponent.text("Money has been edited successfully.", TextColor.GREEN));
                    sender.sendMessage(TextComponent.text("New balance: " + u.getMoney(), TextColor.GREEN));
                })
                .exceptionally(ex -> {
                    sender.sendMessage(TextComponent.text("Unable to edit money: " + ex.getMessage(), TextColor.RED));
                    return null;
                });
    }

    public String getUsage() {
        return "Usage: /azlink [" + String.join("|", COMPLETIONS) + "]";
    }

    private void sendUsage(CommandSender sender) {
        String version = this.plugin.getPlatform().getPluginVersion();
        sender.sendMessage(
                TextComponent.text("AzLink v" + version, TextColor.BLUE)
                        .append(TextComponent.text(". Website: ", TextColor.GRAY))
                        .append(TextComponent.link("https://azuriom.com").color(TextColor.BLUE))
        );
        sender.sendMessage(TextComponent.text("- /azlink setup", TextColor.DARK_GRAY));
        sender.sendMessage(TextComponent.text("- /azlink port <port>", TextColor.DARK_GRAY));
        sender.sendMessage(TextComponent.text("- /azlink status", TextColor.DARK_GRAY));
        sender.sendMessage(TextComponent.text("- /azlink money <add|remove|set> <player> <amount> [reason]", TextColor.DARK_GRAY));
        sender.sendMessage(TextComponent.text("- /azlink money take <player> <amount> [reason] [-then <command>] [-else <command>]", TextColor.DARK_GRAY));
    }

    private void setup(CommandSender sender, String url, String key) {
        if (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }

        if (startsWithIgnoreCase(url, "http:")) {
            sender.sendMessage(TextComponent.text("You should use https to improve security!", TextColor.GOLD));
        }

        this.plugin.getConfig().setSiteKey(key);
        this.plugin.getConfig().setSiteUrl(url);

        showStatus(sender)
                .thenRun(() -> saveConfig(sender))
                .thenRun(this.plugin::restartHttpServer);
    }

    private void saveConfig(CommandSender sender) {
        try {
            this.plugin.saveConfig();
        } catch (IOException e) {
            String info = e.getMessage() + " - " + e.getClass().getName();
            sender.sendMessage(TextComponent.text("An error occurred while saving config: " + info, TextColor.RED));
            this.plugin.getLogger().error("Error while saving config", e);
        }
    }

    private CompletableFuture<Void> showStatus(CommandSender sender) {
        return this.plugin.getHttpClient()
                .verifyStatus()
                .thenRun(() -> sender.sendMessage(TextComponent.text("Linked to the website successfully.", TextColor.GREEN)))
                .thenRun(this.plugin::fetch)
                .whenComplete((v, ex) -> {
                    if (ex != null) {
                        sender.sendMessage(TextComponent.text("Unable to connect to the website: " + ex.getMessage(), TextColor.RED));
                    }
                });
    }

    private static boolean startsWithIgnoreCase(String string, String prefix) {
        if (string.length() < prefix.length()) {
            return false;
        }

        return string.regionMatches(true, 0, prefix, 0, prefix.length());
    }
}
