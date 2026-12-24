package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.RollbackException;
import jakarta.transaction.Transactional;
import jakarta.validation.ValidationException;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;

import com.vaadin.flow.server.VaadinSession;

import de.vptr.aimathtutor.dto.Permission;
import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.dto.UserDto;
import de.vptr.aimathtutor.dto.UserRankDto;
import de.vptr.aimathtutor.dto.UserRankViewDto;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.entity.UserRankEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.UserRankRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.AuthService;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestUserRankFactory;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.narayana.jta.QuarkusTransactionException;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

/**
 * Integration tests for UserRankService. Tests CRUD operations, searching, and permission management for user ranks.
 */
@QuarkusTest
@DisplayName("UserRankService Tests")
class UserRankServiceTest {

    private static final String NAME_TAKEN = "A rank with this name already exists";

    private static final String NAME_CHARACTERS = "Name may contain only letters a-z, the accented letters of"
            + " most European languages, digits, spaces and ASCII punctuation";

    private static final String ADMIN_RANK_PUBLIC_ID = "01ARZ3NDEKTSV4RRFFQ69G5FAV";

    // The mocked PermissionService accepts any credentials; the service's own checks are tested with it
    private static final SessionCredentials CREDENTIALS =
            new SessionCredentials("admin-public-id", "stamp", "session-key");

    @Inject
    UserRankService userRankService;

    @InjectSpy
    UserRankRepository userRankRepository;

    @InjectSpy
    UserRepository userRepository;

    @Inject
    UserService userService;

    @Inject
    EntityManager em;

    @InjectMock
    PermissionService permissionService;

    @BeforeEach
    @Transactional
    void setUp() {
        // The caller is an administrator unless a test says otherwise, so the privilege ceiling never applies. The
        // rank is read first: a call on a spy inside thenReturn() leaves the stubbing unfinished.
        final var adminRank = this.userRankRepository.findByPublicId(ADMIN_RANK_PUBLIC_ID).orElseThrow();
        when(this.permissionService.findCurrentUserRank()).thenReturn(adminRank);
    }

    @Test
    @DisplayName("Create a new rank with default permissions")
    @TestTransaction
    void testCreateRank() {
        final UserRankDto rankDto = new UserRankDto();
        rankDto.name = "TestRank";
        rankDto.set(Permission.ADMIN_VIEW, true);
        rankDto.set(Permission.EXERCISE_ADD, true);
        rankDto.set(Permission.USER_EDIT, false);

        final UserRankViewDto created = this.userRankService.createRank(rankDto);

        assertNotNull(created);
        assertEquals("TestRank", created.name);
        assertTrue(created.has(Permission.ADMIN_VIEW));
        assertTrue(created.has(Permission.EXERCISE_ADD));
        assertFalse(created.has(Permission.USER_EDIT));
    }

    @Test
    @DisplayName("Get all ranks")
    @TestTransaction
    void testGetAllRanks() {
        // Setup: Create multiple ranks
        final String name1 = "AllRanks_" + UUID.randomUUID().toString().substring(0, 8);
        this.userRankService.createRank(TestUserRankFactory.named(name1));

        final String name2 = "AllRanks_" + UUID.randomUUID().toString().substring(0, 8);
        this.userRankService.createRank(TestUserRankFactory.named(name2));

        // Test: Get all ranks
        final List<UserRankViewDto> allRanks = this.userRankService.getAllRanks(CREDENTIALS);

        assertFalse(allRanks.isEmpty());
        assertTrue(allRanks.stream().anyMatch(r -> name1.equals(r.name)));
        assertTrue(allRanks.stream().anyMatch(r -> name2.equals(r.name)));
    }

    @Test
    @DisplayName("A rank list read inside a rank write that rolls back does not outlive it")
    void testGetAllRanks_afterRolledBackWrite() {
        final String name = "RolledBack_" + UUID.randomUUID().toString().substring(0, 8);
        // Running to the end of a transaction marked for rollback reports the rollback as an exception; a failed
        // assertion inside would be its cause instead
        final var rollback =
                assertThrows(QuarkusTransactionException.class, () -> QuarkusTransaction.requiringNew().run(() -> {
                    this.userRankService.createRank(TestUserRankFactory.named(name));
                    assertTrue(
                            this.userRankService.getAllRanks(CREDENTIALS).stream().anyMatch(r -> name.equals(r.name)));
                    QuarkusTransaction.setRollbackOnly();
                }));
        assertInstanceOf(RollbackException.class, rollback.getCause());

        assertFalse(this.userRankService.getAllRanks(CREDENTIALS).stream().anyMatch(r -> name.equals(r.name)));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("A rank list read by another transaction during a rank write does not outlive its commit")
    void testGetAllRanks_afterCommittedWrite() {
        final String name = "Committed_" + UUID.randomUUID().toString().substring(0, 8);
        try {
            QuarkusTransaction.requiringNew().run(() -> {
                this.userRankService.createRank(TestUserRankFactory.named(name));
                // Another request's read while the write is still open sees the ranks as they were before it
                assertFalse(QuarkusTransaction.requiringNew().call(() -> this.userRankService.getAllRanks(CREDENTIALS))
                        .stream().anyMatch(r -> name.equals(r.name)));
            });

            assertTrue(this.userRankService.getAllRanks(CREDENTIALS).stream().anyMatch(r -> name.equals(r.name)));
        } finally {
            QuarkusTransaction.requiringNew()
                    .run(() -> this.userRankService.getAllRanks(CREDENTIALS).stream().filter(r -> name.equals(r.name))
                            .forEach(r -> this.userRankRepository.deleteByPublicId(r.publicId)));
        }
    }

    @Test
    @DisplayName("getAllRanks and searchRanks require the administration view and propagate its refusal")
    void testListReads_requireAdminView() {
        this.userRankService.getAllRanks(CREDENTIALS);
        this.userRankService.searchRanks(CREDENTIALS, "admin");
        this.userRankService.searchRanks(CREDENTIALS, "");
        verify(this.permissionService, times(3)).requireAdminView(CREDENTIALS);

        doThrow(new PermissionDeniedException("view the administration")).when(this.permissionService)
                .requireAdminView(CREDENTIALS);
        assertThrows(PermissionDeniedException.class, () -> this.userRankService.getAllRanks(CREDENTIALS));
        assertThrows(PermissionDeniedException.class, () -> this.userRankService.searchRanks(CREDENTIALS, "admin"));
        assertThrows(PermissionDeniedException.class, () -> this.userRankService.searchRanks(CREDENTIALS, ""));
        doThrow(new ValidationException(AppConstants.SESSION_ENDED_MESSAGE)).when(this.permissionService)
                .requireAdminView(CREDENTIALS);
        assertThrows(ValidationException.class, () -> this.userRankService.getAllRanks(CREDENTIALS));
        assertThrows(ValidationException.class, () -> this.userRankService.searchRanks(CREDENTIALS, "admin"));
    }

    @Test
    @DisplayName("Search ranks by query")
    @TestTransaction
    void testSearchRanks() {
        // Setup: Create ranks with unique names
        final UserRankDto rank1 = new UserRankDto();
        rank1.name = "TestAdminRank123";
        this.userRankService.createRank(rank1);

        final UserRankDto rank2 = new UserRankDto();
        rank2.name = "TestUserRank456";
        this.userRankService.createRank(rank2);

        // Test: Search for "admin" (should find TestAdminRank123)
        final List<UserRankViewDto> results = this.userRankService.searchRanks(CREDENTIALS, "admin");

        assertTrue(results.stream().anyMatch(r -> "TestAdminRank123".equals(r.name)));

        // The query is normalized as names are: a full-width first letter still finds it
        final var fullWidth = this.userRankService.searchRanks(CREDENTIALS, "\uFF34estAdminRank"); // U+FF34
        assertTrue(fullWidth.stream().anyMatch(r -> "TestAdminRank123".equals(r.name)));
        assertTrue(this.userRankService.searchRanks(CREDENTIALS, "\u00a0TestAdminRank\u00a0").stream()
                .anyMatch(r -> "TestAdminRank123".equals(r.name)), "no-break spaces around the text");

        // A capital I with a dot above lowercases differently in Java and PostgreSQL, but must still be found
        final UserRankDto dotted = new UserRankDto();
        dotted.name = "İstanbul Rank";
        this.userRankService.createRank(dotted);
        assertTrue(this.userRankService.searchRanks(CREDENTIALS, "İstanbul").stream()
                .anyMatch(r -> "İstanbul Rank".equals(r.name)));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Update rank permissions")
    @TestTransaction
    void testUpdateRank() {
        // Setup: Create a rank
        final UserRankDto rankDto = new UserRankDto();
        rankDto.name = "TestRankToUpdate";
        rankDto.set(Permission.ADMIN_VIEW, false);
        rankDto.set(Permission.EXERCISE_ADD, false);
        final UserRankViewDto created = this.userRankService.createRank(rankDto);

        // Test: Update the rank
        final UserRankDto updateDto = new UserRankDto();
        updateDto.name = "TestRankToUpdate";
        updateDto.set(Permission.ADMIN_VIEW, true);
        updateDto.set(Permission.EXERCISE_ADD, true);
        updateDto.set(Permission.EXERCISE_EDIT, true);
        final UserRankViewDto updated = this.userRankService.updateRank(created.publicId, updateDto);

        assertTrue(updated.has(Permission.ADMIN_VIEW));
        assertTrue(updated.has(Permission.EXERCISE_ADD));
        assertTrue(updated.has(Permission.EXERCISE_EDIT));
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest(name = "{0}")
    @EnumSource(Permission.class)
    @DisplayName("updateRank turns a permission the DTO leaves out off")
    @TestTransaction
    void updateRankTreatsMissingPermissionAsFalse(final Permission permission) {
        final UserRankDto createDto = TestUserRankFactory.named("Rank_" + UUID.randomUUID().toString().substring(0, 8));
        createDto.set(permission, true);
        final UserRankViewDto created = this.userRankService.createRank(createDto);

        final UserRankDto updateDto = TestUserRankFactory.named("Rank_" + UUID.randomUUID().toString().substring(0, 8));
        final UserRankViewDto updated = this.userRankService.updateRank(created.publicId, updateDto);

        assertFalse(updated.has(permission));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Search with empty query returns all ranks")
    @TestTransaction
    void testSearchWithEmptyQuery() {
        // Setup: Create a rank
        final String name = "EmptySearch_" + UUID.randomUUID().toString().substring(0, 8);
        this.userRankService.createRank(TestUserRankFactory.named(name));

        // Test: Search with null/empty query should return all
        final List<UserRankViewDto> allWithNull = this.userRankService.searchRanks(CREDENTIALS, null);
        final List<UserRankViewDto> allWithEmpty = this.userRankService.searchRanks(CREDENTIALS, "");

        assertFalse(allWithNull.isEmpty());
        assertFalse(allWithEmpty.isEmpty());
        assertTrue(allWithNull.stream().anyMatch(r -> name.equals(r.name)));
        assertTrue(allWithEmpty.stream().anyMatch(r -> name.equals(r.name)));
    }

    @Test
    @DisplayName("Update non-existent rank is refused")
    @Transactional
    void testUpdateNonExistentRank() {
        final UserRankDto updateDto = new UserRankDto();
        updateDto.name = "NonExistent";

        final var ex = assertThrows(ValidationException.class,
                () -> this.userRankService.updateRank("00000000000000000000000000", updateDto));
        assertEquals("User rank not found", ex.getMessage());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    @DisplayName("Create rank with a null, empty or blank name throws validation exception")
    @Transactional
    void testCreateRankWithoutName(@Nullable final String name) {
        final UserRankDto rankDto = new UserRankDto();
        rankDto.name = name;

        assertThrows(ValidationException.class, () -> this.userRankService.createRank(rankDto));
    }

    @Test
    @DisplayName("deleteRank returns false for unknown publicId")
    @Transactional
    void testDeleteRank_notFound() {
        final boolean deleted = this.userRankService.deleteRank("00000000000000000000000000");
        assertFalse(deleted);
    }

    @Test
    @DisplayName("getCurrentUserRank returns null when no VaadinSession exists")
    void testCurrentUserRank_withNullSession() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            mockedSession.when(VaadinSession::getCurrent).thenReturn(null);
            assertNull(this.userRankService.getCurrentUserRank());
        }
    }

    @Test
    @DisplayName("getCurrentUserRank returns null when session has no user public ID attribute")
    void testCurrentUserRank_withNullPublicId() {
        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = mock(VaadinSession.class);
            when(mockSess.getAttribute(AppConstants.SESSION_KEY_USER_PUBLIC_ID)).thenReturn(null);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);
            assertNull(this.userRankService.getCurrentUserRank());
        }
    }

    @Test
    @DisplayName("getCurrentUserRank returns rank DTO when session has a user public ID and user has a rank")
    @TestTransaction
    void testCurrentUserRank_withValidSessionAndRank() {
        final UserRankDto rankDto = new UserRankDto();
        rankDto.name = "CurrentRankTest_" + UUID.randomUUID().toString().substring(0, 8);
        final UserRankViewDto rank = this.userRankService.createRank(rankDto);

        final var admin = this.userRepository.findByUsername("admin");
        assertNotNull(admin, "Seeded admin must exist");
        admin.activated = true;
        admin.banned = false;
        admin.rank = this.userRankRepository.findByPublicId(rank.publicId).orElseThrow();
        this.userRepository.persist(admin);

        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = mock(VaadinSession.class);
            stubSessionUser(mockSess, admin);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);

            final UserRankViewDto result = this.userRankService.getCurrentUserRank();
            assertNotNull(result);
            assertEquals(rank.name, result.name);
        }
    }

    @ParameterizedTest(name = "banned={0}, activated={1}")
    @CsvSource({ "true, true", "false, false" })
    @DisplayName("getCurrentUserRankEntity returns null for a banned or deactivated current user")
    @TestTransaction
    void currentRankIsNullForBannedOrInactiveUser(final boolean banned, final boolean activated) {
        final String username = this.createActiveUser(ADMIN_RANK_PUBLIC_ID);
        final var user = this.userRepository.findByUsername(username);
        assertNotNull(user);
        user.banned = banned;
        user.activated = activated;

        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = mock(VaadinSession.class);
            stubSessionUser(mockSess, user);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);

            assertNull(this.userRankService.getCurrentUserRankEntity());
        }
    }

    @Test
    @DisplayName("getCurrentUserRankEntity returns null when the session's credential stamp no longer matches")
    @TestTransaction
    void currentRankIsNullForStampMismatch() {
        final var user = this.userRepository.findByUsername(this.createActiveUser(ADMIN_RANK_PUBLIC_ID));
        assertNotNull(user);

        try (MockedStatic<VaadinSession> mockedSession = mockStatic(VaadinSession.class)) {
            final VaadinSession mockSess = mock(VaadinSession.class);
            stubSessionUser(mockSess, user);
            mockedSession.when(VaadinSession::getCurrent).thenReturn(mockSess);
            assertNotNull(this.userRankService.getCurrentUserRankEntity());

            user.password = "$2a$10$aDifferentHashThatIsNotTheOriginalOneAtAllxxxxxxxxxxxxxxxxxx";

            assertNull(this.userRankService.getCurrentUserRankEntity());
        }
    }

    private static void stubSessionUser(final VaadinSession session, final UserEntity user) {
        when(session.getAttribute(AppConstants.SESSION_KEY_USER_PUBLIC_ID)).thenReturn(user.publicId);
        when(session.getAttribute(AppConstants.SESSION_KEY_CREDENTIAL_STAMP))
                .thenReturn(AuthService.credentialStamp(user.password));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("deleteRank refuses when users are assigned to the rank")
    @TestTransaction
    void testDeleteRank_withAssignedUsers() {
        final UserRankViewDto rank = this.createRank("ConflictRank_");
        this.createActiveUser(rank.publicId);

        final var ex = assertThrows(ValidationException.class, () -> this.userRankService.deleteRank(rank.publicId));
        assertEquals("Cannot delete rank because 1 user(s) are assigned to this rank. "
                + "Please reassign these users to a different rank before deleting.", ex.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("deleteRank refuses when a user assigned after its count fails the foreign key")
    @TestTransaction
    void testDeleteRank_foreignKeyViolation() {
        final UserRankViewDto rank = this.createRank("FkRank_");
        this.createActiveUser(rank.publicId);
        // As when another transaction assigns the user between the count and the delete: the count misses the user,
        // and the session does not hold it
        this.userRepository.flush();
        this.em.clear();
        doReturn(0L).when(this.userRepository).countByRankPublicId(rank.publicId);

        final var ex = assertThrows(ValidationException.class, () -> this.userRankService.deleteRank(rank.publicId));

        assertEquals("Cannot delete rank because users are assigned to this rank. "
                + "Please reassign these users to a different rank before deleting.", ex.getMessage());
        final var cause = assertInstanceOf(ConstraintViolationException.class, ex.getCause());
        assertEquals(ConstraintKind.FOREIGN_KEY, cause.getKind());
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest(name = "{0}")
    @MethodSource("failuresOtherThanForeignKeyOrUnique")
    @DisplayName("deleteRank lets a persistence failure other than a foreign-key violation through unchanged")
    @TestTransaction
    void testDeleteRank_otherPersistenceFailure(final PersistenceException failure) {
        final UserRankViewDto rank = this.createRank("FailingRank_");
        doThrow(failure).when(this.userRankRepository).flush();

        assertSame(failure,
                assertThrows(PersistenceException.class, () -> this.userRankService.deleteRank(rank.publicId)));
    }

    /**
     * Each row: label, the name of a rank created first (empty for none), the name to create, and the outcome:
     * {@code TAKEN} (refused with the name-taken message), {@code LENGTH} (refused with the length message), a value
     * starting {@code U+} (refused with the character message naming that code point), or anything else, the stored
     * name. A {@code %s} stands for a suffix unique to the case.
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false,
            value = { "non-ASCII spaces||Tea\u00A0\u2003cher %s\u00A0|Tea cher %s", // U+00A0 U+2003
                    "ideographic and Ogham spaces||\u3000Rank\u1680%s|Rank %s", // U+3000 U+1680
                    "extra ASCII spaces||Tea  cher %s |Tea cher %s", // ASCII only
                    "decomposed letter||Schu\u0308ler %s|Sch\u00FCler %s", // U+0308 U+00FC
                    "full-width letter||\uFF34utor %s|Tutor %s", // U+FF34
                    "sharp s||Stra\u00DFe %s|Stra\u00DFe %s", // U+00DF
                    "Polish letters||\u0141\u00F3d\u017A %s|\u0141\u00F3d\u017A %s", // U+0141 U+00F3 U+017A
                    "Turkish dotted capital I||\u0130stanbul %s|\u0130stanbul %s", // U+0130
                    "Latin-1 range edges||\u00C0\u00D6\u00D8 %s|\u00C0\u00D6\u00D8 %s", // U+00C0 U+00D6 U+00D8
                    "upper range edges||\u00F6\u00F8\u017E %s|\u00F6\u00F8\u017E %s", // U+00F6 U+00F8 U+017E
                    "long s||Ma\u017Fter %s|Master %s", // U+017F, which NFKC maps to s
                    "extra spaces held|Dup Rank %s|  Dup   Rank %s |TAKEN", // ASCII only
                    "trailing no-break space held|Twin %s|Twin %s\u00A0|TAKEN", // U+00A0
                    "leading no-break space held|Twin %s|\u00A0Twin %s|TAKEN", // U+00A0
                    "no-break space held|Twin %s|Twin\u00A0%s|TAKEN", // U+00A0
                    "ideographic space held|Twin %s|Twin\u3000%s|TAKEN", // U+3000
                    "Ogham space held|Twin %s|Twin\u1680%s|TAKEN", // U+1680, which NFKC keeps
                    "full-width letter held|Twin %s|\uFF34win %s|TAKEN", // U+FF34
                    "decomposed letter held|Sch\u00FCler %s|Schu\u0308ler %s|TAKEN", // U+00FC U+0308
                    "leading control held|Twin %s|\u0007Twin %s|TAKEN", // U+0007, which trim removes
                    "expansion past 100||\uFDFA\uFDFA\uFDFA\uFDFA\uFDFA\uFDFA%s|LENGTH", // U+FDFA: NFKC gives 18 chars
                    "zero-width space||Rank \u200B%s|U+200B", // U+200B
                    "byte order mark||Rank \uFEFF%s|U+FEFF", // U+FEFF
                    "soft hyphen||Rank \u00AD%s|U+00AD", // U+00AD
                    "Hangul filler||Rank \u3164%s|U+1160", // U+3164, which NFKC maps to U+1160
                    "variation selector||Rank \uFE0F%s|U+FE0F", // U+FE0F
                    "Braille blank||Rank \u2800%s|U+2800", // U+2800
                    "grapheme joiner||Rank \u034F%s|U+034F", // U+034F
                    "bell||Rank \u0007%s|U+0007", // U+0007
                    "delete||Rank \u007F%s|U+007F", // U+007F
                    "bidi override||\u202ERank %s|U+202E", // U+202E
                    "accent without precomposed form||Rank x\u0301%s|U+0301", // U+0301
                    "Cyrillic letter||T\u0435acher %s|U+0435", // U+0435
                    "small capital||Tea\u1D04her %s|U+1D04", // U+1D04
                    "IPA letter||Tea\u0261her %s|U+0261", // U+0261
                    "click letter||Tea\u01C0her %s|U+01C0", // U+01C0
                    "multiplication sign||Ta\u00D7i %s|U+00D7", // U+00D7
                    "division sign||Rank \u00F7%s|U+00F7", // U+00F7
                    "inverted question mark||Rank \u00BF%s|U+00BF", // U+00BF, just below the range
                    "b with stroke||Rank \u0180%s|U+0180", // U+0180, just above the range
                    "L with middle dot||Rank \u013F%s|U+00B7", // U+013F, which NFKC splits into L and U+00B7
                    "comma-below s||Rank \u0219%s|U+0219", // U+0219
                    "typographic apostrophe||Teacher\u2019s %s|U+2019", // U+2019
                    "emoji sequence||\uD83D\uDC69\u200D\uD83C\uDFEB %s|U+1F469" // U+1F469 U+200D U+1F3EB
            })
    @DisplayName("createRank stores a name in canonical form and refuses a taken or invalid one")
    @TestTransaction
    void testCreateRank_nameRules(final String label, @Nullable final String held, final String name,
            final String outcome) {
        final String suffix = UUID.randomUUID().toString().substring(0, 8);
        if (held != null) {
            this.userRankService.createRank(TestUserRankFactory.named(held.formatted(suffix)));
        }
        final var dto = TestUserRankFactory.named(name.formatted(suffix));
        final String refusal = "TAKEN".equals(outcome) ? NAME_TAKEN
                : "LENGTH".equals(outcome) ? "Name must be between 1 and 100 characters"
                : outcome.startsWith("U+") ? NAME_CHARACTERS + " (found " + outcome + ")" : null;

        if (refusal == null) {
            final var created = this.userRankService.createRank(dto);
            assertEquals(outcome.formatted(suffix), created.name);
            this.em.clear();
            assertEquals(outcome.formatted(suffix),
                    this.userRankRepository.findByPublicId(created.publicId).orElseThrow().name);
        } else {
            final var ex = assertThrows(ValidationException.class, () -> this.userRankService.createRank(dto));
            assertEquals(refusal, ex.getMessage());
            assertNull(ex.getCause());
        }
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false,
            value = { "same name|''", "no-break space added|\u00A0" })
    @DisplayName("updateRank refuses a rename to another rank's name, also with a non-breaking space added")
    @TestTransaction
    void testUpdateRank_nameTaken(final String label, final String difference) {
        final UserRankViewDto a = this.createRank("TakenA_");
        final UserRankViewDto b = this.createRank("TakenB_");

        final var ex = assertThrows(ValidationException.class,
                () -> this.userRankService.updateRank(b.publicId, TestUserRankFactory.named(a.name + difference)));

        assertEquals(NAME_TAKEN, ex.getMessage());
        assertNull(ex.getCause());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("updateRank refuses a stored name the rule refuses, even for a permission-only edit")
    @TestTransaction
    void testUpdateRank_legacyNameBlocksSaveUntilRenamed() {
        final String suffix = UUID.randomUUID().toString().substring(0, 8);
        final UserRankViewDto created = this.userRankService.createRank(TestUserRankFactory.named("Legacy " + suffix));
        this.userRankRepository.findByPublicId(created.publicId).orElseThrow().name = "Legacy\u200B " + suffix;
        this.em.flush();
        this.em.clear();
        final UserRankDto dto =
                new UserRankViewDto(this.userRankRepository.findByPublicId(created.publicId).orElseThrow())
                        .toUserRankDto();
        dto.set(Permission.COMMENT_ADD, !dto.has(Permission.COMMENT_ADD));

        final var ex =
                assertThrows(ValidationException.class, () -> this.userRankService.updateRank(created.publicId, dto));
        assertEquals(NAME_CHARACTERS + " (found U+200B)", ex.getMessage());

        dto.name = "Legacy " + suffix;
        final var updated = this.userRankService.updateRank(created.publicId, dto);
        assertEquals("Legacy " + suffix, updated.name);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createRank refuses a name taken after the check, through the unique constraint")
    @TestTransaction
    void testCreateRank_uniqueViolation() {
        final UserRankViewDto a = this.createRank("RaceA_");
        // As when another administrator saves the name between the check and the insert
        doReturn(Optional.empty()).when(this.userRankRepository).findByName(a.name);

        final var ex = assertThrows(ValidationException.class,
                () -> this.userRankService.createRank(TestUserRankFactory.named(a.name)));

        assertEquals(NAME_TAKEN, ex.getMessage());
        assertEquals(ConstraintKind.UNIQUE,
                assertInstanceOf(ConstraintViolationException.class, ex.getCause()).getKind());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("updateRank refuses a rename to a name taken after the check, through the unique constraint")
    @TestTransaction
    void testUpdateRank_uniqueViolation() {
        final UserRankViewDto a = this.createRank("RaceA_");
        final UserRankViewDto b = this.createRank("RaceB_");
        doReturn(Optional.empty()).when(this.userRankRepository).findByName(a.name);

        final var ex = assertThrows(ValidationException.class,
                () -> this.userRankService.updateRank(b.publicId, TestUserRankFactory.named(a.name)));

        assertEquals(NAME_TAKEN, ex.getMessage());
        assertEquals(ConstraintKind.UNIQUE,
                assertInstanceOf(ConstraintViolationException.class, ex.getCause()).getKind());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("failuresOtherThanForeignKeyOrUnique")
    @DisplayName("createRank lets a persistence failure other than a unique violation through unchanged")
    @TestTransaction
    void testCreateRank_otherPersistenceFailure(final PersistenceException failure) {
        doThrow(failure).when(this.userRankRepository).persist(any(UserRankEntity.class));

        assertSame(failure, assertThrows(PersistenceException.class,
                () -> this.userRankService.createRank(TestUserRankFactory.named("Failing_" + UUID.randomUUID()))));
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest(name = "{0}")
    @MethodSource("failuresOtherThanForeignKeyOrUnique")
    @DisplayName("updateRank lets a persistence failure other than a unique violation through unchanged")
    @TestTransaction
    void testUpdateRank_otherPersistenceFailure(final PersistenceException failure) {
        final UserRankViewDto rank = this.createRank("FailingRename_");
        doThrow(failure).when(this.userRankRepository).flush();

        assertSame(failure, assertThrows(PersistenceException.class,
                () -> this.userRankService.updateRank(rank.publicId, TestUserRankFactory.named(rank.name))));
    }

    @ParameterizedTest(name = "without {0}")
    @EnumSource(Permission.class)
    @DisplayName("The rank holding the last active administrators cannot lose a permission")
    @TestTransaction
    void lastAdministratorRankKeepsAdministration(final Permission permission) {
        final UserRankViewDto rank = this.createAdministratorRankWithUser();

        final var e = assertThrows(ValidationException.class, this.editRank(rank, permission));
        assertEquals(AppConstants.LAST_ADMINISTRATOR_MESSAGE, e.getMessage());
    }

    @Test
    @DisplayName("The rank holding the last active administrators can be edited when it keeps every permission")
    @TestTransaction
    void lastAdministratorRankCanBeEditedWithoutStripping() {
        final UserRankViewDto rank = this.createAdministratorRankWithUser();

        assertDoesNotThrow(this.editRank(rank, null));
        assertTrue(UserRepository
                .grantsAdministration(this.userRankRepository.findByPublicId(rank.publicId).orElseThrow()));
    }

    @ParameterizedTest(name = "without {0}")
    @EnumSource(Permission.class)
    @DisplayName("A rank can lose a permission while an administrator outside it remains")
    @TestTransaction
    void administratorRankCanLoseAdministrationWhileAnotherRemains(final Permission permission) {
        final UserRankViewDto rank = this.createAdministratorRankWithUser();
        this.createActiveUser(ADMIN_RANK_PUBLIC_ID);

        assertDoesNotThrow(this.editRank(rank, permission));
        assertFalse(UserRepository
                .grantsAdministration(this.userRankRepository.findByPublicId(rank.publicId).orElseThrow()));
    }

    @Test
    @DisplayName("A rank can lose a permission when there is no active administrator to protect")
    @TestTransaction
    void administratorRankCanLoseAdministrationWithoutActiveAdministrators() {
        final UserRankViewDto rank = this.createAdministratorRankWithUser();
        this.banActiveAdministrators(null);

        assertDoesNotThrow(this.editRank(rank, Permission.USER_EDIT));
        assertFalse(UserRepository
                .grantsAdministration(this.userRankRepository.findByPublicId(rank.publicId).orElseThrow()));
    }

    /**
     * Persistence failures of a rank's delete, create or rename that are neither a foreign-key nor a unique violation.
     */
    static Stream<Arguments> failuresOtherThanForeignKeyOrUnique() {
        return Stream.of(Arguments.of(Named.of("plain", new PersistenceException("Connection lost"))),
                Arguments.of(Named.of("check constraint",
                        new ConstraintViolationException("Check failed", new SQLException("Check failed", "23514"),
                                ConstraintKind.CHECK, "rank_check"))),
                Arguments.of(Named.of("not-null constraint", new ConstraintViolationException("Not null failed",
                        new SQLException("Not null failed", "23502"), ConstraintKind.NOT_NULL, "rank_not_null"))));
    }

    /**
     * Creates a rank granting every permission, with one active user, and bans every active administrator outside it,
     * so that user is the only one. The test transaction rolls the bans back.
     */
    @SuppressWarnings("NullAway")
    private UserRankViewDto createAdministratorRankWithUser() {
        final UserRankViewDto rank = this.userRankService.createRank(TestUserRankFactory.rankWithout(null));
        this.createActiveUser(rank.publicId);
        this.banActiveAdministrators(rank.publicId);
        return rank;
    }

    /** Bans every active administrator, except those holding the given rank if it is not null. */
    @SuppressWarnings("NullAway")
    private void banActiveAdministrators(@Nullable final String keptRankPublicId) {
        this.userRepository.findAll().stream().filter(
                u -> UserRepository.isActiveAdministrator(u) && !Objects.equals(keptRankPublicId, u.rank.publicId))
                .forEach(u -> u.banned = true);
    }

    private UserRankViewDto createRank(final String namePrefix) {
        final UserRankDto rankDto = new UserRankDto();
        rankDto.name = namePrefix + UUID.randomUUID().toString().substring(0, 8);
        rankDto.set(Permission.COMMENT_ADD, true);
        return this.userRankService.createRank(rankDto);
    }

    @SuppressWarnings("NullAway")
    private String createActiveUser(final String rankPublicId) {
        final UserDto userDto = new UserDto();
        final String suffix = UUID.randomUUID().toString().substring(0, 8);
        userDto.username = "rankuser_" + suffix;
        userDto.password = "P@ssw0rd1";
        userDto.rankPublicId = rankPublicId;
        userDto.activated = true;
        return this.userService.createUser(userDto).username;
    }

    /**
     * Builds the call that edits a rank granting every permission. It sends the whole rank under a new name, switching
     * off {@code stripped}.
     */
    @SuppressWarnings("NullAway")
    private Executable editRank(final UserRankViewDto rank, @Nullable final Permission stripped) {
        final UserRankDto dto = TestUserRankFactory.rankWithout(stripped);
        return () -> this.userRankService.updateRank(rank.publicId, dto);
    }
}
