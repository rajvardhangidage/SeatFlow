package com.seatflow.booking;

import com.seatflow.booking.client.CatalogClient.CatalogSlot;
import com.seatflow.booking.client.CatalogClient.CatalogStation;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import java.util.stream.LongStream;

/** Helpers for tests that fire many requests at the same moment. */
final class ConcurrencyTestSupport {

    private ConcurrencyTestSupport() {
    }

    /** The result of one concurrent call: either a value or the exception it threw. */
    record Outcome<T>(T value, Throwable error) {
        boolean succeeded() {
            return error == null;
        }
    }

    /**
     * Starts n tasks, makes them all wait at a starting line, releases them together, and collects
     * what each one returned or threw. Releasing together is what makes real lock races happen.
     */
    static <T> List<Outcome<T>> runTogether(int n, IntFunction<Callable<T>> taskFor) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            CountDownLatch ready = new CountDownLatch(n);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Outcome<T>>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Callable<T> task = taskFor.apply(i);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        return new Outcome<>(task.call(), null);
                    } catch (Throwable t) {
                        return new Outcome<>(null, t);
                    }
                }));
            }
            ready.await(30, TimeUnit.SECONDS);
            go.countDown();
            List<Outcome<T>> outcomes = new ArrayList<>();
            for (Future<Outcome<T>> f : futures) {
                outcomes.add(f.get(60, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    /** A catalog answer for a slot starting in 5 hours, with stations 1..stationCount at 100.00 each. */
    static CatalogSlot catalogSlot(long slotId, int stationCount) {
        Instant start = Instant.now().plus(Duration.ofHours(5));
        List<CatalogStation> stations = LongStream.rangeClosed(1, stationCount)
                .mapToObj(i -> new CatalogStation(i, "PC-" + i, "STANDARD", 1, (int) i, new BigDecimal("100.00")))
                .toList();
        return new CatalogSlot(slotId, 1L, "Neon Arena", 9L, "Valorant", "PC", start,
                start.plus(Duration.ofHours(1)), "OPEN", stations);
    }
}
