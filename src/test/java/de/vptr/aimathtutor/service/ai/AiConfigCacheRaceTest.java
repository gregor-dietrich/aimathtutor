package de.vptr.aimathtutor.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.RollbackException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import de.vptr.aimathtutor.dto.AiConfigDto.ConfigCategory;
import de.vptr.aimathtutor.dto.AiConfigDto.ConfigType;
import de.vptr.aimathtutor.dto.AiConfigUpdateDto;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.entity.AiConfigEntity;
import de.vptr.aimathtutor.repository.AiConfigRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.util.TestSessionCredentials;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.narayana.jta.QuarkusTransactionException;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

/**
 * A saved AI setting never stays cached at its old value, whichever way a concurrent reader's fill and the write's
 * commit interleave. Concurrent transactions can't share a test transaction, so every test commits a key of its own and
 * deletes it afterwards.
 */
@QuarkusTest
class AiConfigCacheRaceTest {

    private static final String V0 = "v0";
    private static final String V1 = "v1";
    private static final long TIMEOUT_SECONDS = 30;

    @Inject
    AiConfigService aiConfigService;

    @InjectSpy
    AiConfigRepository aiConfigRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    EntityManager entityManager;

    @Inject
    DataSource dataSource;

    private final String key = "test.cache-race-" + UUID.randomUUID();

    private SessionCredentials credentials;

    private void write(final String value) {
        this.aiConfigService.updateMultipleConfigs(List.of(new AiConfigUpdateDto(this.key, value)), this.credentials);
    }

    /** Commits the key with V0 and the admin's credentials, each in a short transaction of its own. */
    @BeforeEach
    void seed() {
        this.credentials = QuarkusTransaction.requiringNew().call(() -> {
            final var entity = new AiConfigEntity();
            entity.configKey = this.key;
            entity.configValue = V0;
            entity.configType = ConfigType.STRING;
            entity.category = ConfigCategory.GENERAL;
            this.aiConfigRepository.persist(entity);
            final var admin = Objects.requireNonNull(this.userRepository.findByUsername("admin"), "Seeded admin");
            return TestSessionCredentials.of(admin);
        });
        this.aiConfigService.clearCache();
    }

    @AfterEach
    void deleteKey() {
        AiConfigTestSupport.deleteCommittedKey(this.aiConfigRepository, this.entityManager, this.key);
        this.aiConfigService.clearCache();
    }

    @Test
    @DisplayName("A fill that read the old row before a commit and caches after it does not keep the old value")
    void fillCachingAfterCommitIsDiscarded() throws Exception {
        final var readDone = new CountDownLatch(1);
        final var committed = new CountDownLatch(1);
        final var reader = new Thread[1];
        doAnswer(invocation -> {
            final var result = invocation.callRealMethod();
            if (Thread.currentThread().equals(reader[0])) {
                readDone.countDown();
                assertTrue(committed.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "The write never committed");
            }
            return result;
        }).when(this.aiConfigRepository).findByConfigKey(this.key);

        try (var executor = Executors.newSingleThreadExecutor(runnable -> {
            reader[0] = new Thread(runnable, "cache-race-reader");
            return reader[0];
        })) {
            final Future<String> read = executor.submit(() -> this.aiConfigService.getConfigValue(this.key, null));
            assertTrue(readDone.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "The reader never read the row");
            this.write(V1);
            committed.countDown();
            assertEquals(V0, read.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }

        assertEquals(V1, this.aiConfigService.getConfigValue(this.key, null));
    }

    @Test
    @DisplayName("A value read while the write is uncommitted is not kept after the commit")
    void readBeforeCommitIsEvictedAfterIt() throws Exception {
        final var written = new CountDownLatch(1);
        final var release = new CountDownLatch(1);

        try (var executor = Executors.newSingleThreadExecutor()) {
            final Future<?> writer = executor.submit(() -> QuarkusTransaction.requiringNew().run(() -> {
                this.write(V1);
                written.countDown();
                try {
                    assertTrue(release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "The writer was never released");
                } catch (final InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
            }));
            assertTrue(written.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "The writer never wrote");
            assertEquals(V0, this.aiConfigService.getConfigValue(this.key, null));
            release.countDown();
            writer.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }

        assertEquals(V1, this.aiConfigService.getConfigValue(this.key, null));
    }

    @Test
    @DisplayName("A value cached before a write is evicted in the writing transaction, so a read there sees the write")
    void writeEvictsInsideItsTransaction() {
        // Cached outside a transaction: the second read reaches no row
        assertEquals(V0, this.aiConfigService.getConfigValue(this.key, null));
        clearInvocations(this.aiConfigRepository);
        assertEquals(V0, this.aiConfigService.getConfigValue(this.key, null));
        verify(this.aiConfigRepository, never()).findByConfigKey(this.key);

        final var rollback =
                assertThrows(QuarkusTransactionException.class, () -> QuarkusTransaction.requiringNew().run(() -> {
                    this.write(V1);
                    assertEquals(V1, this.aiConfigService.getConfigValue(this.key, null));
                    QuarkusTransaction.setRollbackOnly();
                }));
        assertInstanceOf(RollbackException.class, rollback.getCause());
    }

    @Test
    @DisplayName("A value read inside a transaction that rolls back is not left cached")
    void rollbackEvictsTheUncommittedValue() {
        // Running to the end of a transaction marked for rollback reports the rollback as an exception; a failed
        // assertion inside would be its cause instead
        final var rollback =
                assertThrows(QuarkusTransactionException.class, () -> QuarkusTransaction.requiringNew().run(() -> {
                    this.write(V1);
                    assertEquals(V1, this.aiConfigService.getConfigValue(this.key, null));
                    QuarkusTransaction.setRollbackOnly();
                }));
        assertInstanceOf(RollbackException.class, rollback.getCause());

        assertEquals(V0, this.aiConfigService.getConfigValue(this.key, null));
    }

    @Test
    @DisplayName("A fill inside a transaction already marked for rollback is not cached")
    void fillInsideRollbackOnlyTransactionIsNotCached() {
        final var rollback =
                assertThrows(QuarkusTransactionException.class, () -> QuarkusTransaction.requiringNew().run(() -> {
                    // Enlists the connection, so the write is not refused for lack of a resource
                    try (var connection = this.dataSource.getConnection()) {
                        assertTrue(connection.isValid(1));
                    } catch (final SQLException e) {
                        throw new IllegalStateException(e);
                    }
                    QuarkusTransaction.setRollbackOnly();
                    this.write(V1);
                    assertEquals(V1, this.aiConfigService.getConfigValue(this.key, null));
                }));
        assertInstanceOf(RollbackException.class, rollback.getCause());

        assertEquals(V0, this.aiConfigService.getConfigValue(this.key, null));
    }
}
