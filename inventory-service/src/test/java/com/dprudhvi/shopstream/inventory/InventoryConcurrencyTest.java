package com.dprudhvi.shopstream.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.OptimisticLockingFailureException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.dprudhvi.shopstream.inventory.exception.InsufficientStockException;
import com.dprudhvi.shopstream.inventory.repository.ReservationRepository;
import com.dprudhvi.shopstream.inventory.repository.StockItemRepository;
import com.dprudhvi.shopstream.inventory.service.InventoryService;

/**
 * Several threads hit the service at the same moment, each in its own
 * transaction, against a real Postgres. Optimistic locking (@Version) is what
 * stops two of them from selling the same unit.
 */
@SpringBootTest
@Testcontainers
class InventoryConcurrencyTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    private static final int THREADS = 10;

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private StockItemRepository stockItemRepository;

    @Autowired
    private ReservationRepository reservationRepository;

    @Test
    void lastUnit_exactlyOneThreadWins() throws Exception {
        Long productId = 201L;
        inventoryService.setStock(productId, 1);

        Outcome outcome = race(productId, 2000L);

        assertEquals(1, outcome.successes.get(), "exactly one reservation must succeed");
        assertEquals(THREADS - 1, outcome.lostOnVersion.get() + outcome.outOfStock.get());
        assertEquals(0, outcome.unexpected.get(), "no other kind of failure");

        assertEquals(0, stockItemRepository.findById(productId).orElseThrow().getQuantity());
        assertEquals(1, reservationCount(productId, 2000L));
    }

    @Test
    void manyThreads_neverOversell_andStockMatchesReservations() throws Exception {
        Long productId = 202L;
        inventoryService.setStock(productId, 5);

        Outcome outcome = race(productId, 3000L);

        int remaining = stockItemRepository.findById(productId).orElseThrow().getQuantity();
        int reserved = reservationCount(productId, 3000L);

        // the invariant: every unit is either still in stock or held by exactly one reservation
        assertEquals(5, remaining + reserved);
        assertEquals(outcome.successes.get(), reserved);
        assertTrue(remaining >= 0);
        assertTrue(reserved >= 1 && reserved <= 5);
        assertEquals(0, outcome.unexpected.get(), "no other kind of failure");
    }

    // The next two need @Retryable on reserve. A thread only loses the race when another one has just
    // saved, so with ten threads nobody can lose more than nine times, and maxRetries = 10 is enough.

    @Test
    void enoughStockForEveryone_everyThreadSucceeds() throws Exception {
        Long productId = 203L;
        inventoryService.setStock(productId, 10);

        Outcome outcome = race(productId, 4000L);

        assertEquals(THREADS, outcome.successes.get(), "nobody may be turned away while stock is left");
        assertEquals(0, stockItemRepository.findById(productId).orElseThrow().getQuantity());
        assertEquals(THREADS, reservationCount(productId, 4000L));
    }

    @Test
    void notEnoughForEveryone_allStockIsSold_andTheRestAreOutOfStock() throws Exception {
        Long productId = 204L;
        inventoryService.setStock(productId, 5);

        Outcome outcome = race(productId, 5000L);

        assertEquals(5, outcome.successes.get(), "every unit must be sold");
        assertEquals(5, outcome.outOfStock.get(), "a clear no, given only when the stock is really gone");
        assertEquals(0, outcome.lostOnVersion.get(), "losing a race must never reach the caller");
        assertEquals(0, stockItemRepository.findById(productId).orElseThrow().getQuantity());
    }

    // ---------- helpers ----------

    /** Ten threads, each a different order asking for 1 unit, released at the same instant. */
    private Outcome race(Long productId, Long firstOrderId) throws Exception {
        Outcome outcome = new Outcome();
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < THREADS; i++) {
            long orderId = firstOrderId + i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();                       // everyone waits here, then starts together
                try {
                    inventoryService.reserve(orderId, productId, 1);
                    outcome.successes.incrementAndGet();
                } catch (OptimisticLockingFailureException e) {
                    outcome.lostOnVersion.incrementAndGet();   // read the same version, lost the write
                } catch (InsufficientStockException e) {
                    outcome.outOfStock.incrementAndGet();      // read after the winner committed
                } catch (RuntimeException e) {
                    outcome.unexpected.incrementAndGet();
                }
                return null;
            }));
        }

        ready.await();
        go.countDown();
        for (Future<?> future : futures) {
            future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();
        return outcome;
    }

    private int reservationCount(Long productId, Long firstOrderId) {
        int count = 0;
        for (int i = 0; i < THREADS; i++) {
            if (reservationRepository.findByOrderIdAndProductId(firstOrderId + i, productId).isPresent()) {
                count++;
            }
        }
        return count;
    }

    private static class Outcome {
        final AtomicInteger successes = new AtomicInteger();
        final AtomicInteger lostOnVersion = new AtomicInteger();
        final AtomicInteger outOfStock = new AtomicInteger();
        final AtomicInteger unexpected = new AtomicInteger();
    }
}
