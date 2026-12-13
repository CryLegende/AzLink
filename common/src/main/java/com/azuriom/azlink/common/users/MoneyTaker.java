package com.azuriom.azlink.common.users;

import com.azuriom.azlink.common.command.MoneyReason;
import com.azuriom.azlink.common.data.UserInfo;
import com.azuriom.azlink.common.logger.LoggerAdapter;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Takes an exact amount of money from a user, or nothing.
 * <p>
 * The website never refuses a removal: it takes what the user has and answers with the old and the new balance. So the
 * amount really taken is read from that answer, and a partial payment is given back at once. The payments of one user
 * run one after the other, so two of them can never both read the same balance.
 */
public class MoneyTaker {

    private static final double EPSILON = 0.000001;

    private final MoneyEditor editor;
    private final Supplier<LoggerAdapter> logger;
    private final Map<Integer, CompletableFuture<?>> queues = new ConcurrentHashMap<>();

    public MoneyTaker(MoneyEditor editor, Supplier<LoggerAdapter> logger) {
        this.editor = editor;
        this.logger = logger;
    }

    /**
     * Never completes exceptionally: any failure is reported as a payment which did not happen.
     */
    public CompletableFuture<Result> take(UserInfo user, double amount, MoneyReason reason) {
        CompletableFuture<Result> payment = new CompletableFuture<>();
        CompletableFuture<?> previous = this.queues.put(user.getId(), payment);
        CompletableFuture<?> last = previous != null ? previous : CompletableFuture.completedFuture(null);

        last.handle((v, ex) -> null)
                .thenCompose(v -> run(user, amount, reason))
                .whenComplete((result, ex) -> {
                    // The queue of a user disappears with its last payment
                    this.queues.remove(user.getId(), payment);

                    if (result != null) {
                        payment.complete(result);
                    } else {
                        this.logger.get().error("Unexpected error in a payment of " + user.getName(), ex);
                        payment.complete(Result.failure(user.getMoney(), describe(ex)));
                    }
                });

        return payment;
    }

    private CompletableFuture<Result> run(UserInfo user, double amount, MoneyReason reason) {
        CompletableFuture<EditMoneyResult> removal;

        try {
            removal = this.editor.edit(user, "remove", amount, reason);
        } catch (RuntimeException e) {
            removal = failed(e);
        }

        return removal.handle((result, ex) -> {
            if (ex != null) {
                this.logger.get().error("Payment of " + amount + " by " + user.getName() + " failed, nothing is considered paid: "
                        + describe(ex) + " (if the website did receive the request, the tokens may have been taken: check the"
                        + " token journal of the player)");
                return CompletableFuture.completedFuture(Result.failure(user.getMoney(), describe(ex)));
            }

            double taken = result.getOldBalance() - result.getNewBalance();
            user.setMoney(result.getNewBalance());

            if (taken + EPSILON >= amount) {
                return CompletableFuture.completedFuture(Result.paid(result.getNewBalance(), taken));
            }

            if (taken <= EPSILON) {
                return CompletableFuture.completedFuture(Result.insufficient(result.getNewBalance(), 0, 0));
            }

            return refund(user, taken, result.getNewBalance(), reason);
        }).thenCompose(future -> future);
    }

    private CompletableFuture<Result> refund(UserInfo user, double taken, double balance, MoneyReason reason) {
        CompletableFuture<EditMoneyResult> refund;

        try {
            refund = this.editor.edit(user, "add", taken, (reason != null ? reason : MoneyReason.ofText(null, null)).refund());
        } catch (RuntimeException e) {
            refund = failed(e);
        }

        return refund.handle((result, ex) -> {
            if (ex != null) {
                this.logger.get().error("REFUND FAILED: " + user.getName() + " (website user " + user.getId() + ") paid " + taken
                        + " of a payment that could not be completed and the refund was not accepted: " + describe(ex)
                        + ". Give the tokens back by hand.");
                return Result.insufficient(balance, taken, 0);
            }

            user.setMoney(result.getNewBalance());

            return Result.insufficient(result.getNewBalance(), taken, taken);
        });
    }

    private static <T> CompletableFuture<T> failed(Throwable ex) {
        CompletableFuture<T> future = new CompletableFuture<>();
        future.completeExceptionally(ex);

        return future;
    }

    private static String describe(Throwable ex) {
        Throwable cause = ex;

        while ((cause instanceof java.util.concurrent.CompletionException || cause instanceof java.util.concurrent.ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }

        return cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
    }

    @FunctionalInterface
    public interface MoneyEditor {

        CompletableFuture<EditMoneyResult> edit(UserInfo user, String action, double amount, MoneyReason reason);
    }

    public static final class Result {

        private final boolean paid;
        private final double balance;
        private final double taken;
        private final double refunded;
        private final String error;

        private Result(boolean paid, double balance, double taken, double refunded, String error) {
            this.paid = paid;
            this.balance = balance;
            this.taken = taken;
            this.refunded = refunded;
            this.error = error;
        }

        static Result paid(double balance, double taken) {
            return new Result(true, balance, taken, 0, null);
        }

        static Result insufficient(double balance, double taken, double refunded) {
            return new Result(false, balance, taken, refunded, null);
        }

        static Result failure(double balance, String error) {
            return new Result(false, balance, 0, 0, error);
        }

        /** True only when the exact amount was taken. */
        public boolean isPaid() {
            return this.paid;
        }

        /** The balance after the payment (and the refund), as far as it is known. */
        public double getBalance() {
            return this.balance;
        }

        /** What the website took from the user at the first attempt. */
        public double getTaken() {
            return this.taken;
        }

        /** What was given back after a partial payment. */
        public double getRefunded() {
            return this.refunded;
        }

        /** Set when the website could not be reached or refused the request. */
        public String getError() {
            return this.error;
        }
    }
}
