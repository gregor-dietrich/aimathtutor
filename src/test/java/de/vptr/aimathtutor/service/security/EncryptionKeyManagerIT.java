package de.vptr.aimathtutor.service.security;

import java.sql.SQLException;

import javax.sql.DataSource;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;

/**
 * Tests for {@link EncryptionKeyManager}: verifies key availability, defensive copying and the query that detects
 * stored encrypted data.
 */
@QuarkusTest
public class EncryptionKeyManagerIT {

    @Inject
    EncryptionKeyManager encryptionKeyManager;

    @Inject
    DataSource dataSource;

    @Test
    @TestTransaction
    public void testEncryptedDataExists_seesStoredEmail() throws SQLException {
        try (var connection = this.dataSource.getConnection(); var statement = connection.createStatement()) {
            Assertions.assertEquals(1,
                    statement.executeUpdate("UPDATE users SET email = '1|x|y' WHERE username = 'admin'"));
        }

        Assertions.assertTrue(EncryptionKeyManager.queryEncryptedDataExists(this.dataSource));
    }

    @Test
    @TestTransaction
    public void testEncryptedDataExists_noEmails_returnsFalse() throws SQLException {
        try (var connection = this.dataSource.getConnection(); var statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE users SET email = NULL, email_blind_index = NULL");
        }

        Assertions.assertFalse(EncryptionKeyManager.queryEncryptedDataExists(this.dataSource));
    }

    @Test
    @TestTransaction
    public void testEncryptedDataExists_blindIndexOnly_returnsTrue() throws SQLException {
        try (var connection = this.dataSource.getConnection(); var statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE users SET email = NULL, email_blind_index = NULL");
            Assertions.assertEquals(1,
                    statement.executeUpdate("UPDATE users SET email_blind_index = 'x' WHERE username = 'admin'"));
        }

        Assertions.assertTrue(EncryptionKeyManager.queryEncryptedDataExists(this.dataSource));
    }

    @Test
    public void testGetMasterKey_returns32Bytes() {
        final byte[] key = this.encryptionKeyManager.getMasterKey();
        Assertions.assertNotNull(key);
        Assertions.assertEquals(32, key.length, "Master key must be 32 bytes (AES-256)");
    }

    @Test
    public void testGetMasterKey_returnsDefensiveCopy() {
        final byte[] key1 = this.encryptionKeyManager.getMasterKey();
        final byte[] key2 = this.encryptionKeyManager.getMasterKey();
        Assertions.assertNotSame(key1, key2, "getMasterKey must return a new array on each call");
    }

    @Test
    public void testGetMasterKey_mutatingReturnedKeyDoesNotAffectInternal() {
        final byte[] key1 = this.encryptionKeyManager.getMasterKey();
        final byte original = key1[0];
        key1[0] = (byte) ~key1[0];
        final byte[] key2 = this.encryptionKeyManager.getMasterKey();
        Assertions.assertEquals(original, key2[0], "Mutating the returned array must not corrupt the internal key");
    }

    @Test
    public void testGetMasterKey_consistentContent() {
        final byte[] key1 = this.encryptionKeyManager.getMasterKey();
        final byte[] key2 = this.encryptionKeyManager.getMasterKey();
        Assertions.assertArrayEquals(key1, key2, "getMasterKey must return the same content each time");
    }
}
