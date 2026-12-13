package com.azuriom.azlink.common.users;

import com.azuriom.azlink.common.command.MoneyReason;
import com.azuriom.azlink.common.data.UserInfo;
import com.azuriom.azlink.common.logger.LoggerAdapter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MoneyTakerTest {

    /** Behaves like the website: remove takes what the user has, never more, and answers old and new balance. */
    private static class FakeSite implements MoneyTaker.MoneyEditor {

        final ExecutorService http = Executors.newFixedThreadPool(4);
        final List<String> calls = new ArrayList<>();
        final List<String> reasons = new ArrayList<>();
        volatile double balance;
        volatile boolean down;
        volatile long delayMillis;
        int running;
        int maxRunning;

        FakeSite(double balance) {
            this.balance = balance;
        }

        @Override
        public CompletableFuture<EditMoneyResult> edit(UserInfo user, String action, double amount, MoneyReason reason) {
            synchronized (this) {
                this.running++;
                this.maxRunning = Math.max(this.maxRunning, this.running);
            }

            return CompletableFuture.supplyAsync(() -> {
                try {
                    if (this.delayMillis > 0) {
                        Thread.sleep(this.delayMillis);
                    }

                    if (this.down) {
                        throw new CompletionException(new IOException("site unreachable"));
                    }

                    // The website does its read and its write without any lock: that is the race to avoid
                    double old = this.balance;
                    double updated = action.equals("add") ? old + amount : old - Math.min(amount, old);
                    this.balance = updated;

                    synchronized (this) {
                        this.calls.add(action + " " + amount);
                        this.reasons.add(reason == null ? null : reason.getText());
                    }

                    return new EditMoneyResult(old, updated);
                } catch (InterruptedException e) {
                    throw new CompletionException(e);
                } finally {
                    synchronized (this) {
                        this.running--;
                    }
                }
            }, this.http);
        }
    }

    private static final class Log implements LoggerAdapter {

        final List<String> errors = new ArrayList<>();

        public void info(String message) { }
        public void info(String message, Throwable throwable) { }
        public void warn(String message) { }
        public void warn(String message, Throwable throwable) { }
        public void error(String message) { this.errors.add(message); }
        public void error(String message, Throwable throwable) { this.errors.add(message); }
    }

    private FakeSite site;
    private Log log;

    @BeforeEach
    void setUp() {
        this.log = new Log();
    }

    @AfterEach
    void tearDown() {
        this.site.http.shutdownNow();
    }

    private MoneyTaker taker(double balance) {
        this.site = new FakeSite(balance);

        return new MoneyTaker(this.site, () -> this.log);
    }

    private static MoneyReason reason() {
        return null;
    }

    @Test
    void fullPayment() throws Exception {
        MoneyTaker taker = taker(25);
        UserInfo user = new UserInfo(1, "Jeff", 25);

        MoneyTaker.Result result = taker.take(user, 10, reason()).get(5, TimeUnit.SECONDS);

        assertTrue(result.isPaid());
        assertEquals(15, result.getBalance());
        assertEquals(15, user.getMoney());
        assertEquals(List.of("remove 10.0"), this.site.calls);
        assertNull(result.getError());
    }

    @Test
    void exactBalanceIsEnough() throws Exception {
        MoneyTaker taker = taker(10);

        MoneyTaker.Result result = taker.take(new UserInfo(1, "Jeff", 10), 10, reason()).get(5, TimeUnit.SECONDS);

        assertTrue(result.isPaid());
        assertEquals(0, this.site.balance);
    }

    @Test
    void insufficientBalanceGivesBackWhatWasTaken() throws Exception {
        MoneyTaker taker = taker(4);
        UserInfo user = new UserInfo(1, "Jeff", 4);

        MoneyTaker.Result result = taker.take(user, 10, reason()).get(5, TimeUnit.SECONDS);

        assertFalse(result.isPaid());
        assertEquals(4, result.getTaken());
        assertEquals(4, result.getRefunded());
        assertEquals(4, this.site.balance);
        assertEquals(4, user.getMoney());
        assertEquals(List.of("remove 10.0", "add 4.0"), this.site.calls);
        assertEquals("refund", this.site.reasons.get(1));
        assertTrue(this.log.errors.isEmpty());
    }

    @Test
    void refundKeepsTheReason() throws Exception {
        MoneyTaker taker = taker(4);
        MoneyReason reason = MoneyReason.ofText("Deco box", "test");

        taker.take(new UserInfo(1, "Jeff", 4), 10, reason).get(5, TimeUnit.SECONDS);

        assertEquals("Deco box", this.site.reasons.get(0));
        assertEquals("Deco box (refund)", this.site.reasons.get(1));
    }

    @Test
    void emptyBalanceRefundsNothing() throws Exception {
        MoneyTaker taker = taker(0);

        MoneyTaker.Result result = taker.take(new UserInfo(1, "Jeff", 0), 10, reason()).get(5, TimeUnit.SECONDS);

        assertFalse(result.isPaid());
        assertEquals(0, result.getTaken());
        assertEquals(List.of("remove 10.0"), this.site.calls);
        assertEquals(0, this.site.balance);
    }

    @Test
    void siteDownMeansNothingPaid() throws Exception {
        MoneyTaker taker = taker(50);
        this.site.down = true;

        MoneyTaker.Result result = taker.take(new UserInfo(1, "Jeff", 50), 10, reason()).get(5, TimeUnit.SECONDS);

        assertFalse(result.isPaid());
        assertNotNull(result.getError());
        assertTrue(result.getError().contains("site unreachable"));
        assertEquals(1, this.log.errors.size());
        assertTrue(this.log.errors.get(0).contains("nothing is considered paid"));
        assertEquals(50, this.site.balance);
    }

    @Test
    void failedRefundIsLoggedLoudly() throws Exception {
        this.site = new FakeSite(4);
        // The removal works, then the website goes away before the refund
        MoneyTaker taker = new MoneyTaker((user, action, amount, reason) -> {
            CompletableFuture<EditMoneyResult> answer = this.site.edit(user, action, amount, reason);

            if (action.equals("remove")) {
                return answer.thenApply(r -> {
                    this.site.down = true;
                    return r;
                });
            }

            return answer;
        }, () -> this.log);

        MoneyTaker.Result result = taker.take(new UserInfo(1, "Jeff", 4), 10, reason()).get(5, TimeUnit.SECONDS);

        assertFalse(result.isPaid());
        assertEquals(4, result.getTaken());
        assertEquals(0, result.getRefunded());
        assertEquals(1, this.log.errors.size());
        assertTrue(this.log.errors.get(0).startsWith("REFUND FAILED"));
    }

    @Test
    void paymentsOfOneUserNeverOverlap() throws Exception {
        // Balance 10: two payments of 10 at the same time, only one may pass
        MoneyTaker taker = taker(10);
        this.site.delayMillis = 100;
        UserInfo user = new UserInfo(1, "Jeff", 10);

        CompletableFuture<MoneyTaker.Result> first = taker.take(user, 10, reason());
        CompletableFuture<MoneyTaker.Result> second = taker.take(user, 10, reason());

        MoneyTaker.Result r1 = first.get(5, TimeUnit.SECONDS);
        MoneyTaker.Result r2 = second.get(5, TimeUnit.SECONDS);

        assertTrue(r1.isPaid());
        assertFalse(r2.isPaid());
        assertEquals(0, r2.getTaken());
        assertEquals(1, this.site.maxRunning);
        assertEquals(0, this.site.balance);
        assertEquals(List.of("remove 10.0", "remove 10.0"), this.site.calls);
    }

    @Test
    void manyConcurrentPaymentsNeverOverspend() throws Exception {
        MoneyTaker taker = taker(30);
        UserInfo user = new UserInfo(1, "Jeff", 30);
        List<CompletableFuture<MoneyTaker.Result>> all = new ArrayList<>();

        for (int i = 0; i < 8; i++) {
            all.add(taker.take(user, 10, reason()));
        }

        long paid = 0;

        for (CompletableFuture<MoneyTaker.Result> f : all) {
            if (f.get(10, TimeUnit.SECONDS).isPaid()) {
                paid++;
            }
        }

        assertEquals(3, paid);
        assertEquals(0, this.site.balance);
        assertEquals(1, this.site.maxRunning);
    }

    @Test
    void anotherUserIsNotBlocked() throws Exception {
        MoneyTaker taker = taker(100);
        this.site.delayMillis = 200;

        CompletableFuture<MoneyTaker.Result> a = taker.take(new UserInfo(1, "A", 100), 10, reason());
        CompletableFuture<MoneyTaker.Result> b = taker.take(new UserInfo(2, "B", 100), 10, reason());

        a.get(5, TimeUnit.SECONDS);
        b.get(5, TimeUnit.SECONDS);

        assertEquals(2, this.site.maxRunning);
    }

    @Test
    void aFailedPaymentDoesNotBlockTheNextOne() throws Exception {
        MoneyTaker taker = taker(50);
        UserInfo user = new UserInfo(1, "Jeff", 50);

        this.site.down = true;
        assertFalse(taker.take(user, 10, reason()).get(5, TimeUnit.SECONDS).isPaid());

        this.site.down = false;
        assertTrue(taker.take(user, 10, reason()).get(5, TimeUnit.SECONDS).isPaid());
        assertEquals(40, this.site.balance);
    }
}
