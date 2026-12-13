package com.azuriom.azlink.common.users;

import com.azuriom.azlink.common.AzLinkPlugin;
import com.azuriom.azlink.common.command.MoneyReason;
import com.azuriom.azlink.common.data.UserInfo;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class UserManager {

    private final Map<String, UserInfo> usersByName = new ConcurrentHashMap<>();
    private final AzLinkPlugin plugin;
    private final MoneyTaker moneyTaker;

    public UserManager(AzLinkPlugin plugin) {
        this.plugin = plugin;
        this.moneyTaker = new MoneyTaker(
                (user, action, amount, reason) -> plugin.getHttpClient().editMoney(user, action, amount, reason),
                plugin::getLogger
        );
    }

    public Optional<UserInfo> getUserByName(String name) {
        return Optional.ofNullable(this.usersByName.get(name));
    }

    public void addUser(UserInfo user) {
        this.usersByName.put(user.getName(), user);
    }

    public CompletableFuture<UserInfo> editMoney(UserInfo user, MoneyAction action, double amount) {
        return editMoney(user, action, amount, null);
    }

    /**
     * Edit the money of a user and tell the website why, in the {@code reason} and {@code caller} fields of the request.
     */
    public CompletableFuture<UserInfo> editMoney(UserInfo user, MoneyAction action, double amount, MoneyReason reason) {
        return this.plugin.getHttpClient().editMoney(user, action.toString(), amount, reason)
                .thenApply(result -> {
                    user.setMoney(result.getNewBalance());
                    return user;
                });
    }

    /**
     * Take exactly {@code amount} from the user, or nothing: see {@link MoneyTaker}.
     */
    public CompletableFuture<MoneyTaker.Result> takeMoney(UserInfo user, double amount, MoneyReason reason) {
        return this.moneyTaker.take(user, amount, reason);
    }

    /**
     * @deprecated Use {@link #editMoney(UserInfo, MoneyAction, double)} instead.
     */
    @Deprecated
    public CompletableFuture<UserInfo> editMoney(UserInfo user, String action, double amount) {
        return editMoney(user, MoneyAction.valueOf(action.toUpperCase()), amount);
    }
}
