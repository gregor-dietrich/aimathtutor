package de.vptr.aimathtutor.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Pins the sub-keys {@link EncryptionService} derives from a master key to values computed outside the app: with other
 * sub-keys, stored emails can no longer be read or looked up.
 */
@ExtendWith(MockitoExtension.class)
class EncryptionServiceKeyDerivationTest {

    private static final String EMAIL = "alice@example.com";

    @Mock
    private EncryptionKeyManager keyManager;

    @InjectMocks
    private EncryptionService encryptionService;

    @BeforeEach
    void setUp() {
        final var master = new byte[32];
        for (int i = 0; i < master.length; i++) {
            master[i] = (byte) i;
        }
        when(this.keyManager.getMasterKey()).thenReturn(master);
        this.encryptionService.init();
    }

    @Test
    @DisplayName("an email encrypted under the documented encryption key decrypts")
    void testDecrypt_knownEnvelope() {
        assertEquals(EMAIL,
                this.encryptionService.decrypt("1|AAECAwQFBgcICQoL|keHXKRoEjgf6xBz0vB7s4TuWSMwEHn0qi49OY1UeHBm9"));
    }

    @Test
    @DisplayName("the blind index of an email is the one the documented index key gives")
    void testGenerateBlindIndex_knownValue() {
        assertEquals("OevnuYnKOZsHVyvyIbGhF1d+b+HWxafTu5rD4vnCd4k=", this.encryptionService.generateBlindIndex(EMAIL));
    }
}
