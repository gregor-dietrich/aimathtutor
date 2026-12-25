package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import jakarta.validation.ValidationException;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.dto.UserGroupDto;
import de.vptr.aimathtutor.dto.UserGroupFilter;
import de.vptr.aimathtutor.dto.UserGroupViewDto;
import de.vptr.aimathtutor.entity.UserGroupEntity;
import de.vptr.aimathtutor.entity.UserGroupMetaEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.UserGroupMetaRepository;
import de.vptr.aimathtutor.repository.UserGroupRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.TestTexts;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

@QuarkusTest
class UserGroupServiceTest {

    // The mocked PermissionService accepts any credentials; the service's own checks are tested with it
    private static final SessionCredentials CREDENTIALS =
            new SessionCredentials("admin-public-id", "stamp", "session-key");

    @Inject
    private UserGroupService userGroupService;

    @Inject
    private UserGroupRepository userGroupRepository;

    @Inject
    private EntityManager em;

    @InjectSpy
    private UserGroupMetaRepository userGroupMetaRepository;

    @Inject
    private UserRepository userRepository;

    @InjectMock
    private PermissionService permissionService;

    @BeforeEach
    void setUpPermissionService() {
        Mockito.doNothing().when(this.permissionService).requireUserGroupAdd();
        Mockito.doNothing().when(this.permissionService).requireUserGroupEdit();
        Mockito.doNothing().when(this.permissionService).requireUserGroupDelete();
    }

    private UserGroupDto buildDto() {
        final var dto = new UserGroupDto();
        dto.name = "group_" + UUID.randomUUID().toString().substring(0, 8);
        return dto;
    }

    @Test
    @DisplayName("Should throw ValidationException when creating group with null name")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingGroupWithNullName() {
        final UserGroupDto groupDto = new UserGroupDto();
        groupDto.name = null;

        assertThrows(ValidationException.class, () -> {
            this.userGroupService.createGroup(groupDto);
        });
    }

    @Test
    @DisplayName("Should throw ValidationException when creating group with empty name")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingGroupWithEmptyName() {
        final UserGroupDto groupDto = new UserGroupDto();
        groupDto.name = "";

        assertThrows(ValidationException.class, () -> {
            this.userGroupService.createGroup(groupDto);
        });
    }

    @Test
    @DisplayName("Should throw ValidationException when creating group with whitespace name")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingGroupWithWhitespaceName() {
        final UserGroupDto groupDto = new UserGroupDto();
        groupDto.name = "   ";

        assertThrows(ValidationException.class, () -> {
            this.userGroupService.createGroup(groupDto);
        });
    }

    @Test
    @DisplayName("Should create group with valid name")
    @TestTransaction
    void shouldCreateGroupWithValidName() {
        final UserGroupDto dto = this.buildDto();

        final UserGroupViewDto created = this.userGroupService.createGroup(dto);

        assertNotNull(created);
        assertNotNull(created.publicId);
        assertEquals(dto.name, created.name);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should add user to group and list them")
    @TestTransaction
    void shouldAddUserToGroupAndListMembership() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "Seeded student1 should exist");

        this.userGroupService.addUserToGroup(student.publicId, group.publicId);

        final var groupEntity = this.userGroupRepository.findByPublicId(group.publicId).orElseThrow();
        final var members = this.userGroupService.getUsersInGroup(CREDENTIALS, group.publicId);
        assertEquals(1, members.size());
        assertEquals("student1", members.get(0).username);
        verify(this.permissionService).requireAdminView(CREDENTIALS);
        assertTrue(this.userGroupMetaRepository.isUserInGroup(student.id, groupEntity.id));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should remove user from group")
    @TestTransaction
    void shouldRemoveUserFromGroup() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        this.userGroupService.addUserToGroup(student.publicId, group.publicId);

        final boolean removed = this.userGroupService.removeUserFromGroup(student.publicId, group.publicId);

        assertTrue(removed);
        final var groupEntity = this.userGroupRepository.findByPublicId(group.publicId).orElseThrow();
        assertFalse(this.userGroupMetaRepository.isUserInGroup(student.id, groupEntity.id));
    }

    @Test
    @DisplayName("Should refuse an unknown group")
    @TestTransaction
    void shouldRefuseUnknownGroup() {
        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.getUsersInGroup(CREDENTIALS, "00000000000000000000000000"));
        assertEquals("Group not found", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("getUsersInGroup propagates the administration-view refusal")
    @TestTransaction
    void shouldRefuseMembersWithoutAdminView() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        Mockito.doThrow(new PermissionDeniedException("view the administration")).when(this.permissionService)
                .requireAdminView(CREDENTIALS);

        assertThrows(PermissionDeniedException.class,
                () -> this.userGroupService.getUsersInGroup(CREDENTIALS, group.publicId));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should delete group by id")
    @TestTransaction
    void shouldDeleteGroup() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());

        final boolean deleted = this.userGroupService.deleteGroup(group.publicId);
        final var groupEntity = this.userGroupRepository.findByPublicId(group.publicId).orElse(null);

        assertTrue(deleted);
        assertNull(groupEntity);
    }

    static Stream<String> blankNames() {
        return TestTexts.blankLookingCharacters();
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest
    @MethodSource("blankNames")
    @DisplayName("createGroup and updateGroup refuse a name that displays as blank")
    @TestTransaction
    void testGroupName_displayingAsBlank_refused(final String blank) {
        final UserGroupViewDto created = this.userGroupService.createGroup(this.buildDto());
        final UserGroupDto dto = new UserGroupDto();
        dto.name = blank;

        final var onCreate = assertThrows(ValidationException.class, () -> this.userGroupService.createGroup(dto));
        final var onUpdate =
                assertThrows(ValidationException.class, () -> this.userGroupService.updateGroup(created.publicId, dto));

        assertEquals(ValidationException.class, onCreate.getClass());
        assertEquals("Name is required", onCreate.getMessage());
        assertEquals(ValidationException.class, onUpdate.getClass());
        assertEquals("Name is required", onUpdate.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("createGroup and updateGroup refuse a name holding a NUL character")
    @TestTransaction
    void testGroupName_nulCharacter_refused() {
        final UserGroupViewDto created = this.userGroupService.createGroup(this.buildDto());
        final UserGroupDto dto = new UserGroupDto();
        dto.name = "a" + Character.toString(0) + "b";

        final var onCreate = assertThrows(ValidationException.class, () -> this.userGroupService.createGroup(dto));
        final var onUpdate =
                assertThrows(ValidationException.class, () -> this.userGroupService.updateGroup(created.publicId, dto));

        assertEquals(ValidationException.class, onCreate.getClass());
        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, onCreate.getMessage());
        assertEquals(ValidationException.class, onUpdate.getClass());
        assertEquals(AppConstants.NUL_CHARACTER_MESSAGE, onUpdate.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("updateGroup replaces group name")
    @TestTransaction
    void testUpdateGroup_replacesName() {
        final UserGroupViewDto created = this.userGroupService.createGroup(this.buildDto());

        final UserGroupDto update = new UserGroupDto();
        update.name = "Updated Group Name";

        final UserGroupViewDto updated = this.userGroupService.updateGroup(created.publicId, update);

        assertEquals("Updated Group Name", updated.name);
    }

    @Test
    @DisplayName("updateGroup refuses an unknown group publicId")
    @TestTransaction
    void testUpdateGroup_unknownGroup_refused() {
        final UserGroupDto update = new UserGroupDto();
        update.name = "Updated Group Name";

        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.updateGroup("00000000000000000000nonexistent", update));
        assertEquals("Group not found", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("updateGroup refuses a stale version and keeps the other administrator's name")
    @TestTransaction
    void testUpdateGroup_staleVersion_refused() {
        final UserGroupViewDto loaded = this.userGroupService.createGroup(this.buildDto());
        final UserGroupDto other = loaded.toUserGroupDto();
        other.name = "Renamed by another administrator";
        this.userGroupService.updateGroup(loaded.publicId, other);
        // The dialog as loaded, saved unchanged
        final UserGroupDto stale = loaded.toUserGroupDto();

        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.updateGroup(loaded.publicId, stale));

        assertEquals(AppConstants.STALE_EDIT_MESSAGE, thrown.getMessage());
        assertEquals(other.name, this.storedGroup(loaded.publicId).name);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("updateGroup accepts the current version and returns the stored, newer one")
    @TestTransaction
    void testUpdateGroup_currentVersion() {
        final UserGroupViewDto loaded = this.userGroupService.createGroup(this.buildDto());
        final UserGroupDto update = loaded.toUserGroupDto();
        assertEquals(loaded.version, update.version);
        update.name = "Updated Group Name";

        final UserGroupViewDto updated = this.userGroupService.updateGroup(loaded.publicId, update);

        assertTrue(updated.version > loaded.version);
        assertEquals(updated.version, this.storedGroup(loaded.publicId).version);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("updateGroup without a version skips the check")
    @TestTransaction
    void testUpdateGroup_noVersion() {
        final UserGroupViewDto loaded = this.userGroupService.createGroup(this.buildDto());
        final UserGroupDto update = loaded.toUserGroupDto();
        update.name = "Renamed by another administrator";
        this.userGroupService.updateGroup(loaded.publicId, update);
        update.version = null;
        update.name = "Updated Group Name";

        this.userGroupService.updateGroup(loaded.publicId, update);

        assertEquals("Updated Group Name", this.storedGroup(loaded.publicId).name);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("adding and removing a member keeps the group's version, so an open group dialog can still be saved")
    @TestTransaction
    void testMembership_keepsGroupVersion() {
        final UserGroupViewDto loaded = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");

        this.userGroupService.addUserToGroup(student.publicId, loaded.publicId);
        assertEquals(loaded.version, this.storedGroup(loaded.publicId).version);
        assertTrue(this.userGroupService.removeUserFromGroup(student.publicId, loaded.publicId));

        assertEquals(loaded.version, this.storedGroup(loaded.publicId).version);
    }

    /** Writes pending changes and empties the persistence context, so that the group is read as stored. */
    @SuppressWarnings("NullAway")
    private UserGroupEntity storedGroup(@Nullable final String publicId) {
        this.em.flush();
        this.em.clear();
        return this.userGroupRepository.findByPublicId(publicId).orElseThrow();
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("findGroups without a condition lists a newly created group")
    @TestTransaction
    void testFindGroups_noCondition() {
        final UserGroupViewDto created = this.userGroupService.createGroup(this.buildDto());

        final var all = this.userGroupService.findGroups(CREDENTIALS, new UserGroupFilter(null, null));
        assertNotNull(all);
        assertTrue(all.stream().anyMatch(g -> g.publicId.equals(created.publicId)),
                "Newly created group should be listed");
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("addUserToGroup refuses an unknown userPublicId")
    @TestTransaction
    void addUserToGroup_userNotFound_refused() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.addUserToGroup("00000000000000000000nonexistent", group.publicId));
        assertEquals("User not found", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("addUserToGroup refuses an unknown groupPublicId")
    @TestTransaction
    void addUserToGroup_groupNotFound_refused() {
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "Seeded student1 should exist");
        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.addUserToGroup(student.publicId, "00000000000000000000nonexistent"));
        assertEquals("Group not found", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("addUserToGroup refuses a user who is already a member")
    @TestTransaction
    void addUserToGroup_alreadyMember_refused() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "Seeded student1 should exist");
        this.userGroupService.addUserToGroup(student.publicId, group.publicId);
        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.addUserToGroup(student.publicId, group.publicId));
        assertEquals("User is already in this group", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("addUserToGroup refuses an add that gets past the membership check and fails the unique constraint")
    @TestTransaction
    void addUserToGroup_uniqueViolation_refused() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        this.userGroupService.addUserToGroup(student.publicId, group.publicId);
        final var groupEntity = this.userGroupRepository.findByPublicId(group.publicId).orElseThrow();
        // As when another administrator adds the same user between the check and the insert
        Mockito.doReturn(false).when(this.userGroupMetaRepository).isUserInGroup(student.id, groupEntity.id);

        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.addUserToGroup(student.publicId, group.publicId));

        assertEquals("User is already in this group", thrown.getMessage());
        assertEquals(ConstraintKind.UNIQUE,
                assertInstanceOf(ConstraintViolationException.class, thrown.getCause()).getKind());
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest(name = "{0}")
    @MethodSource("failuresOtherThanUnique")
    @DisplayName("addUserToGroup lets a persistence failure other than a unique violation through unchanged")
    @TestTransaction
    void addUserToGroup_otherPersistenceFailure(final PersistenceException failure) {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        Mockito.doThrow(failure).when(this.userGroupMetaRepository).persist(Mockito.any(UserGroupMetaEntity.class));

        assertSame(failure, assertThrows(PersistenceException.class,
                () -> this.userGroupService.addUserToGroup(student.publicId, group.publicId)));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("removeUserFromGroup returns false when user is not a member")
    @TestTransaction
    void removeUserFromGroup_notMember_returnsFalse() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "Seeded student1 should exist");
        final boolean removed = this.userGroupService.removeUserFromGroup(student.publicId, group.publicId);
        assertFalse(removed);
    }

    @Test
    @DisplayName("findGroups finds a name with a dotted capital I")
    @TestTransaction
    void testFindGroups_dottedCapitalI() {
        final UserGroupDto dto = this.buildDto();
        dto.name = "İstanbul";
        this.userGroupService.createGroup(dto);

        final var results = this.userGroupService.findGroups(CREDENTIALS, new UserGroupFilter("İstanbul", null));
        assertTrue(results.stream().anyMatch(g -> "İstanbul".equals(g.name)));
    }

    @Test
    @DisplayName("A group listing requires the administration view once")
    @TestTransaction
    void shouldRequireAdminViewForGroupRead() {
        this.userGroupService.findGroups(CREDENTIALS, new UserGroupFilter(null, null));

        verify(this.permissionService).requireAdminView(CREDENTIALS);
    }

    @Test
    @DisplayName("A group listing propagates the refusal and returns no data")
    @TestTransaction
    void shouldRefuseGroupReadWithoutAdminView() {
        Mockito.doThrow(new PermissionDeniedException("view the administration")).when(this.permissionService)
                .requireAdminView(CREDENTIALS);

        assertThrows(PermissionDeniedException.class,
                () -> this.userGroupService.findGroups(CREDENTIALS, new UserGroupFilter(null, null)));
    }

    @Test
    @DisplayName("A session that ended refuses the group read")
    @TestTransaction
    void shouldRefuseGroupReadOfEndedSession() {
        Mockito.doThrow(new ValidationException("session ended")).when(this.permissionService)
                .requireAdminView(CREDENTIALS);

        assertThrows(ValidationException.class,
                () -> this.userGroupService.findGroups(CREDENTIALS, new UserGroupFilter(null, null)));
    }

    /** Persistence failures of a membership insert that are not a unique violation. */
    static Stream<Arguments> failuresOtherThanUnique() {
        return Stream.of(Arguments.of(Named.of("plain", new PersistenceException("Connection lost"))),
                Arguments.of(Named.of("foreign key",
                        new ConstraintViolationException("Foreign key failed",
                                new SQLException("Foreign key failed", "23503"), ConstraintKind.FOREIGN_KEY,
                                "user_groups_meta_user_id_fkey"))));
    }

    /**
     * Runs the calls the way a view does, with no test transaction, so the service's own transaction commits or fails
     * as in production. The groups it commits are deleted afterwards.
     */
    @Test
    @DisplayName("createGroup and updateGroup refuse a name over the column length and store nothing")
    void testGroupName_tooLong_refusedAndNothingStored() {
        final String unique = UUID.randomUUID().toString();
        final String tooLong = unique + "x".repeat(AppConstants.USER_GROUP_NAME_MAX_LENGTH + 1 - unique.length());
        final String longest = unique + "y".repeat(AppConstants.USER_GROUP_NAME_MAX_LENGTH - unique.length());
        final String original = "orig_" + unique;
        try {
            final String createdId =
                    Objects.requireNonNull(this.userGroupService.createGroup(this.dtoNamed(original)).publicId);

            final var onCreate = assertThrows(ValidationException.class,
                    () -> this.userGroupService.createGroup(this.dtoNamed(tooLong)));
            final var onUpdate = assertThrows(ValidationException.class,
                    () -> this.userGroupService.updateGroup(createdId, this.dtoNamed(tooLong)));

            assertEquals("Name must be at most 255 characters", onUpdate.getMessage());
            assertEquals("Name must be at most 255 characters", onCreate.getMessage());
            assertEquals(0, this.countGroupsNamed(tooLong));
            assertEquals(1, this.countGroupsNamed(original));

            final var accepted = this.userGroupService.createGroup(this.dtoNamed(longest));
            assertEquals(longest, accepted.name);
        } finally {
            QuarkusTransaction.requiringNew()
                    .run(() -> this.em.createQuery("DELETE FROM UserGroupEntity g WHERE g.name IN (:n)")
                            .setParameter("n", List.of(original, longest)).executeUpdate());
        }
    }

    private UserGroupDto dtoNamed(final String name) {
        final var dto = new UserGroupDto();
        dto.name = name;
        return dto;
    }

    private long countGroupsNamed(final String name) {
        return QuarkusTransaction.requiringNew()
                .call(() -> this.em.createQuery("SELECT COUNT(g) FROM UserGroupEntity g WHERE g.name = :n", Long.class)
                        .setParameter("n", name).getSingleResult());
    }
}
